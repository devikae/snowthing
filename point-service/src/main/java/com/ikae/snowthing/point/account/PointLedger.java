package com.ikae.snowthing.point.account;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 적립 트랜잭션(설계 01_point_sqs.md 3장). 엔티티를 읽어 고치지 않고 SQL 한 문장씩 처리한다.
 *
 * <p>중복과 하루 상한은 SELECT로 읽고 비교하지 않고 영향 행 수로 판정한다. 읽고 비교하면 두 트랜잭션이 같은 값을 읽고 둘 다 통과할 수 있다. 영향 행 판정은
 * 드라이버의 useAffectedRows=true에 기댄다(application.yml의 hikari data-source-properties).
 *
 * <p>잠금 순서는 언제나 history, daily, account다. 교착이나 잠금 대기 초과로 롤백되면 메시지가 지워지지 않아 다시 오고, 처음부터 다시 판정한다.
 *
 * <p>잔액이 실제로 오르면(ACCRUED) {@link PointAccruedEvent}를 트랜잭션 안에서 발행한다. 주간 랭킹은 커밋 뒤에만 받는다(IKA-232).
 */
@Service
public class PointLedger {

    static final int COMMENT_POINTS = 10;
    static final int DAILY_CAP = 100;

    /** 하루 첫 로그인 점수(IKA-232). 댓글 하루 상한(100점)에 세지 않는다(ADR-4702). */
    static final int DAILY_LOGIN_POINTS = 10;

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    @Autowired
    public PointLedger(JdbcClient jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    /** 이벤트를 받을 곳이 없는 테스트용. 랭킹 반영 없이 적립만 한다. */
    public PointLedger(JdbcClient jdbc) {
        this(jdbc, event -> {});
    }

    @Transactional
    public AccrualOutcome accrueComment(CommentAccrual request) {
        Objects.requireNonNull(request, "request");
        // DATETIME(6)은 마이크로초까지 저장하고 그 아래 자릿수는 MySQL이 반올림한다. 23:59:59.9999995 같은 값이 다음 날 0시로
        // 저장되면 accrual_date(전날)와 occurred_at(다음 날)이 어긋나므로, 날짜를 정하기 전에 마이크로초에서 버린다.
        LocalDateTime occurredAt =
                request.occurredAt()
                        .atZoneSameInstant(KST)
                        .toLocalDateTime()
                        .truncatedTo(ChronoUnit.MICROS);
        LocalDate accrualDate = occurredAt.toLocalDate();
        LocalDateTime now = LocalDateTime.now(KST).truncatedTo(ChronoUnit.MICROS);
        String eventId = request.eventId().toString();

        // 1. 내역 먼저. 같은 event_id가 있으면 값이 바뀌지 않아 영향 행이 0이다.
        // 중복을 예외로 받으면 트랜잭션이 롤백 전용이 되고, INSERT IGNORE는 다른 오류까지 삼키므로 둘 다 쓰지 않는다.
        int inserted =
                jdbc.sql(
                                """
                                INSERT INTO point_history (event_id, member_id, reason, amount, source_type, source_id,
                                                           accrual_date, occurred_at, created_at)
                                VALUES (:eventId, :memberId, 'COMMENT_CREATED', :amount, 'COMMENT', :commentId,
                                        :accrualDate, :occurredAt, :now)
                                ON DUPLICATE KEY UPDATE event_id = event_id
                                """)
                        .param("eventId", eventId)
                        .param("memberId", request.memberId())
                        .param("amount", COMMENT_POINTS)
                        .param("commentId", request.commentId())
                        .param("accrualDate", accrualDate)
                        .param("occurredAt", occurredAt)
                        .param("now", now)
                        .update();
        if (inserted == 0) {
            return AccrualOutcome.DUPLICATE;
        }

        // 2. 하루 상한. 행을 만들어 두고 조건부 UPDATE로 올린다.
        // UPDATE는 최신 커밋 값을 읽고(현재 읽기) 조건을 평가하므로 동시 처리에서도 상한을 넘지 않는다.
        jdbc.sql(
                        """
                        INSERT INTO point_daily_accrual (member_id, accrual_date, earned)
                        VALUES (:memberId, :accrualDate, 0)
                        ON DUPLICATE KEY UPDATE earned = earned
                        """)
                .param("memberId", request.memberId())
                .param("accrualDate", accrualDate)
                .update();
        int withinCap =
                jdbc.sql(
                                """
                                UPDATE point_daily_accrual SET earned = earned + :amount
                                 WHERE member_id = :memberId AND accrual_date = :accrualDate
                                   AND earned + :amount <= :cap
                                """)
                        .param("amount", COMMENT_POINTS)
                        .param("memberId", request.memberId())
                        .param("accrualDate", accrualDate)
                        .param("cap", DAILY_CAP)
                        .update();
        if (withinCap == 0) {
            // 상한에 걸린 이벤트도 내역을 0점으로 남긴다. 지우면 같은 메시지가 다음 날 다시 왔을 때 새로 적립될 수 있다.
            jdbc.sql("UPDATE point_history SET amount = 0 WHERE event_id = :eventId")
                    .param("eventId", eventId)
                    .update();
            return AccrualOutcome.CAPPED;
        }

        // 3. 잔액. 계정 행이 없으면 만들고 있으면 더한다. 한 문장이라 읽고 더하고 쓰는 사이에 끼어들 틈이 없다.
        jdbc.sql(
                        """
                        INSERT INTO point_account (member_id, balance, created_at, updated_at)
                        VALUES (:memberId, :amount, :now, :now) AS new
                        ON DUPLICATE KEY UPDATE balance = point_account.balance + new.balance,
                                                updated_at = new.updated_at
                        """)
                .param("memberId", request.memberId())
                .param("amount", COMMENT_POINTS)
                .param("now", now)
                .update();
        events.publishEvent(
                new PointAccruedEvent(request.memberId(), COMMENT_POINTS, request.occurredAt()));
        return AccrualOutcome.ACCRUED;
    }

    /**
     * 하루 첫 로그인 적립 (IKA-232, ADR-4702). 하루 한 번은 eventId가 회원과 날짜에서 정해지는 이름이라 point_history.event_id
     * UNIQUE가 지킨다. 댓글 하루 상한 표(point_daily_accrual)는 건드리지 않는다. 그 표는 댓글 점수만 센다.
     *
     * <p>잠금 순서는 댓글과 같은 history, account다(daily를 건너뛸 뿐 순서를 뒤집지 않는다).
     */
    @Transactional
    public AccrualOutcome accrueDailyLogin(LoginAccrual request) {
        Objects.requireNonNull(request, "request");
        LocalDateTime occurredAt =
                request.occurredAt()
                        .atZoneSameInstant(KST)
                        .toLocalDateTime()
                        .truncatedTo(ChronoUnit.MICROS);
        LocalDate loginDate = occurredAt.toLocalDate();
        LocalDateTime now = LocalDateTime.now(KST).truncatedTo(ChronoUnit.MICROS);

        // source_id는 출석 날짜(yyyyMMdd 숫자)다. 근거가 댓글이 아니라 그날이기 때문이다.
        int inserted =
                jdbc.sql(
                                """
                                INSERT INTO point_history (event_id, member_id, reason, amount, source_type, source_id,
                                                           accrual_date, occurred_at, created_at)
                                VALUES (:eventId, :memberId, 'DAILY_LOGIN', :amount, 'LOGIN', :sourceId,
                                        :accrualDate, :occurredAt, :now)
                                ON DUPLICATE KEY UPDATE event_id = event_id
                                """)
                        .param("eventId", request.eventId().toString())
                        .param("memberId", request.memberId())
                        .param("amount", DAILY_LOGIN_POINTS)
                        .param("sourceId", sourceId(loginDate))
                        .param("accrualDate", loginDate)
                        .param("occurredAt", occurredAt)
                        .param("now", now)
                        .update();
        if (inserted == 0) {
            return AccrualOutcome.DUPLICATE;
        }
        jdbc.sql(
                        """
                        INSERT INTO point_account (member_id, balance, created_at, updated_at)
                        VALUES (:memberId, :amount, :now, :now) AS new
                        ON DUPLICATE KEY UPDATE balance = point_account.balance + new.balance,
                                                updated_at = new.updated_at
                        """)
                .param("memberId", request.memberId())
                .param("amount", DAILY_LOGIN_POINTS)
                .param("now", now)
                .update();
        events.publishEvent(
                new PointAccruedEvent(
                        request.memberId(), DAILY_LOGIN_POINTS, request.occurredAt()));
        return AccrualOutcome.ACCRUED;
    }

    private static long sourceId(LocalDate date) {
        return date.getYear() * 10_000L + date.getMonthValue() * 100L + date.getDayOfMonth();
    }
}
