package com.ikae.snowthing.domain.point.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.comment.entity.Comment;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.point.repository.PointOutboxRepository;

/**
 * 댓글이 공개되는 트랜잭션에서 포인트 적립 요청을 point_outbox에 쓴다 (IKA-130).
 *
 * <p>MANDATORY라서 트랜잭션 밖에서 부르면 바로 실패한다. 댓글이 롤백되면 적립 요청도 함께 사라지고, 커밋되면 반드시 남는다. INSERT가 실패하면 댓글도
 * 롤백된다.
 *
 * <p>부르는 곳은 댓글이 다른 사람에게 보이게 되는 세 경로다. 새 댓글(보류 아님), 관리자 보류 공개, 작성자가 고쳐서 보류 해제. eventId가 댓글에서 정해지므로
 * 같은 댓글이 몇 번 공개되어도 행은 하나다. 비회원 댓글은 받을 계정이 없어 쓰지 않는다. 회원의 익명 댓글과 AI 회원 댓글은 사람 회원과 똑같이 쓴다. 판단은 플래그와
 * 댓글 객체만 보고 DB를 더 조회하지 않는다.
 */
@Component
public class PointOutboxWriter {

    public static final String COMMENT_CREATED = "COMMENT_CREATED";
    public static final String DAILY_LOGIN = "DAILY_LOGIN";
    public static final int PAYLOAD_VERSION = 1;

    /** 출석 적립 행의 comment_id. 컬럼이 NOT NULL이라 마이그레이션 없이 0을 넣는다. 메시지 본문에는 넣지 않는다. */
    static final long NO_COMMENT = 0L;

    /**
     * occurredAt은 소비자가 KST 날짜로 하루 상한을 셀 때 쓰므로 JVM 기본 시간대에 기대지 않는다. 운영 컨테이너는 TZ=Asia/Seoul이지만 CI 같은
     * UTC JVM에서는 9시간 어긋난 값이 들어간다.
     */
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PointOutboxRepository outbox;
    private final Clock clock;
    private final boolean enqueueEnabled;

    public PointOutboxWriter(
            PointOutboxRepository outbox,
            Clock clock,
            @Value("${snowthing.point.enqueue-enabled:false}") boolean enqueueEnabled) {
        this.outbox = outbox;
        this.clock = clock;
        this.enqueueEnabled = enqueueEnabled;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void commentCreated(Comment comment) {
        if (!enqueueEnabled) {
            return;
        }
        Member member = comment.getMember();
        if (member == null) {
            return;
        }
        outbox.insertIfAbsent(
                commentCreatedEventId(comment.getId()),
                COMMENT_CREATED,
                member.getId(),
                comment.getId(),
                PAYLOAD_VERSION,
                LocalDateTime.now(clock.withZone(KST)).truncatedTo(ChronoUnit.MICROS));
    }

    /**
     * 하루 첫 로그인 적립 요청을 쓴다 (IKA-232). 요청 스레드가 아니라 DailyLoginPointRecorder의 작업 스레드에서 부른다. 트랜잭션 없이 문장
     * 하나로 자동 커밋한다. 같은 회원, 같은 KST 날짜면 eventId가 같아서 서버가 여러 대여도 행은 하나다.
     *
     * @param occurredAt 요청을 받은 KST 시각. 날짜가 eventId를 정하므로 쓰는 시각이 아니라 받은 시각을 넘긴다
     */
    public void dailyLogin(long memberId, LocalDateTime occurredAt) {
        LocalDateTime truncated = occurredAt.truncatedTo(ChronoUnit.MICROS);
        outbox.insertIfAbsent(
                dailyLoginEventId(memberId, truncated.toLocalDate()),
                DAILY_LOGIN,
                memberId,
                NO_COMMENT,
                PAYLOAD_VERSION,
                truncated,
                LocalDateTime.now(clock.withZone(KST)).truncatedTo(ChronoUnit.MICROS));
    }

    /**
     * 같은 회원의 같은 KST 날짜 출석은 늘 같은 ID다. point-service LoginAccrual.eventIdFor와 같은 계산이고, 다르면
     * point-service가 INVALID_EVENT_ID로 거른다. 계약 값은 두 앱 테스트에 같이 있다.
     */
    public static String dailyLoginEventId(long memberId, LocalDate kstDate) {
        return UUID.nameUUIDFromBytes(
                        (DAILY_LOGIN + ":" + memberId + ":" + kstDate)
                                .getBytes(StandardCharsets.UTF_8))
                .toString();
    }

    /** 같은 댓글의 적립 사건은 항상 같은 ID가 된다. 무작위 UUID면 다시 공개될 때마다 새 사건이 되어 두 번 적립된다. */
    public static String commentCreatedEventId(long commentId) {
        return UUID.nameUUIDFromBytes(
                        (COMMENT_CREATED + ":" + commentId).getBytes(StandardCharsets.UTF_8))
                .toString();
    }
}
