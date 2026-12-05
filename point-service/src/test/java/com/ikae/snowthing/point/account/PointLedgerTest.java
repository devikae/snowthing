package com.ikae.snowthing.point.account;

import static com.ikae.snowthing.point.account.LedgerTestSupport.KST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 실제 MySQL 시험 스키마에서 적립 트랜잭션을 한 건씩 확인한다. 중복과 상한 판정이 InnoDB와 영향 행 수에 기대므로 가짜 DB로는 검증할 수 없다. 동시 처리는
 * PointLedgerConcurrencyTest에 있다.
 */
@SpringBootTest
class PointLedgerTest {

    private static final long MEMBER_ID = 7L;
    private static final OffsetDateTime NOON = OffsetDateTime.of(2026, 12, 1, 12, 0, 0, 0, KST);

    @Autowired private PointLedger ledger;
    @Autowired private JdbcClient jdbc;

    private LedgerTestSupport db;

    @BeforeEach
    void setUp() {
        db = new LedgerTestSupport(ledger, jdbc);
        db.clearTables();
    }

    @Test
    @DisplayName("같은 eventId가 두 번 오면 한 번만 적립하고 두 번째는 아무것도 바꾸지 않는다")
    void sameEventTwiceAccruesOnce() {
        CommentAccrual request = db.comment(MEMBER_ID, NOON);

        assertThat(ledger.accrueComment(request)).isEqualTo(AccrualOutcome.ACCRUED);
        String afterFirst = db.snapshot(MEMBER_ID);
        assertThat(ledger.accrueComment(request)).isEqualTo(AccrualOutcome.DUPLICATE);

        assertThat(db.snapshot(MEMBER_ID)).isEqualTo(afterFirst);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(10);
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(1);
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(10);
    }

    @Test
    @DisplayName("열 번째 적립이 정확히 100점을 채우고, 열한 번째는 0점 내역만 남기며 잔액과 계정 행을 건드리지 않는다")
    void tenthEventReachesCapExactlyAndEleventhIsCapped() {
        for (int i = 0; i < 9; i++) {
            assertThat(ledger.accrueComment(db.comment(MEMBER_ID, NOON.plusSeconds(i))))
                    .isEqualTo(AccrualOutcome.ACCRUED);
        }
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(90);

        CommentAccrual tenth = db.comment(MEMBER_ID, NOON.plusSeconds(9));
        assertThat(ledger.accrueComment(tenth)).isEqualTo(AccrualOutcome.ACCRUED);
        assertThat(db.historyAmount(tenth.eventId())).isEqualTo(PointLedger.COMMENT_POINTS);
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(PointLedger.DAILY_CAP);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(PointLedger.DAILY_CAP);
        String accountAtCap =
                jdbc.sql(
                                "SELECT CONCAT(balance, '|', updated_at) FROM point_account WHERE member_id = ?")
                        .param(MEMBER_ID)
                        .query(String.class)
                        .single();

        CommentAccrual eleventh = db.comment(MEMBER_ID, NOON.plusSeconds(10));
        assertThat(ledger.accrueComment(eleventh)).isEqualTo(AccrualOutcome.CAPPED);

        assertThat(db.historyAmount(eleventh.eventId())).isZero();
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(11);
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(PointLedger.DAILY_CAP);
        assertThat(
                        jdbc.sql(
                                        "SELECT CONCAT(balance, '|', updated_at) FROM point_account"
                                                + " WHERE member_id = ?")
                                .param(MEMBER_ID)
                                .query(String.class)
                                .single())
                .isEqualTo(accountAtCap);
    }

    @Test
    @DisplayName("상한에 걸린 이벤트가 다시 오면 중복으로 처리하고 새로 적립하지 않는다")
    void cappedEventRedeliveredIsDuplicate() {
        for (int i = 0; i < 10; i++) {
            ledger.accrueComment(db.comment(MEMBER_ID, NOON.plusSeconds(i)));
        }
        CommentAccrual capped = db.comment(MEMBER_ID, NOON.plusMinutes(1));
        assertThat(ledger.accrueComment(capped)).isEqualTo(AccrualOutcome.CAPPED);

        // 날짜는 처리 시각이 아니라 occurredAt 기준이고, 0점 내역이 남아 있어 다시 적립하지 않는다.
        assertThat(ledger.accrueComment(capped)).isEqualTo(AccrualOutcome.DUPLICATE);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(100);
        assertThat(db.historyAmount(capped.eventId())).isZero();
    }

    @Test
    @DisplayName("다음 날에는 상한이 새로 시작한다")
    void capResetsOnNextDay() {
        for (int i = 0; i < 11; i++) {
            ledger.accrueComment(db.comment(MEMBER_ID, NOON.plusSeconds(i)));
        }
        OffsetDateTime nextDay = NOON.plusDays(1);

        assertThat(ledger.accrueComment(db.comment(MEMBER_ID, nextDay)))
                .isEqualTo(AccrualOutcome.ACCRUED);

        assertThat(db.balance(MEMBER_ID)).isEqualTo(110);
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(100);
        assertThat(db.earned(MEMBER_ID, nextDay.toLocalDate())).isEqualTo(10);
    }

    @Test
    @DisplayName("UTC로 보낸 시각도 KST 날짜의 상한으로 센다")
    void accrualDateFollowsKstNotUtc() {
        OffsetDateTime lastSecondKst = OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, KST);
        for (int i = 0; i < 10; i++) {
            ledger.accrueComment(
                    db.comment(MEMBER_ID, lastSecondKst.withOffsetSameInstant(ZoneOffset.UTC)));
        }
        // 2026-11-30T15:00Z는 UTC로는 11월 30일이지만 KST로는 12월 1일 0시다.
        OffsetDateTime midnightKstInUtc =
                OffsetDateTime.of(2026, 11, 30, 15, 0, 0, 0, ZoneOffset.UTC);

        assertThat(ledger.accrueComment(db.comment(MEMBER_ID, midnightKstInUtc)))
                .isEqualTo(AccrualOutcome.ACCRUED);
        assertThat(ledger.accrueComment(db.comment(MEMBER_ID, lastSecondKst)))
                .isEqualTo(AccrualOutcome.CAPPED);

        assertThat(db.earned(MEMBER_ID, LocalDate.of(2026, 11, 30))).isEqualTo(100);
        assertThat(db.earned(MEMBER_ID, LocalDate.of(2026, 12, 1))).isEqualTo(10);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(110);
    }

    static Stream<Arguments> occurredAtEdges() {
        return Stream.of(
                Arguments.of("2026-12-01T00:00:00+09:00", "2026-12-01", "2026-12-01T00:00"),
                Arguments.of(
                        "2026-11-30T23:59:59.999+09:00", "2026-11-30", "2026-11-30T23:59:59.999"),
                Arguments.of(
                        "2026-11-30T23:59:59.999999+09:00",
                        "2026-11-30",
                        "2026-11-30T23:59:59.999999"),
                // 마이크로초 아래 자릿수는 버린다. 반올림하면 저장된 시각이 다음 날 0시가 되어 accrual_date와 어긋난다.
                Arguments.of(
                        "2026-11-30T23:59:59.999999900+09:00",
                        "2026-11-30",
                        "2026-11-30T23:59:59.999999"),
                Arguments.of("2026-11-30T14:59:59.999Z", "2026-11-30", "2026-11-30T23:59:59.999"),
                Arguments.of("2026-11-30T15:00:00Z", "2026-12-01", "2026-12-01T00:00"),
                Arguments.of("2026-11-30T10:00:00-05:00", "2026-12-01", "2026-12-01T00:00"),
                Arguments.of(
                        "2026-11-30T09:59:59.999-05:00", "2026-11-30", "2026-11-30T23:59:59.999"),
                // 보낸 쪽 현지 날짜(12월 1일)가 아니라 KST 날짜(11월 30일)를 쓴다.
                Arguments.of("2026-12-01T01:00:00+14:00", "2026-11-30", "2026-11-30T20:00"));
    }

    @ParameterizedTest(name = "{0} -> KST {1}")
    @MethodSource("occurredAtEdges")
    @DisplayName("occurredAt은 어느 오프셋으로 와도 KST 날짜와 KST 시각으로 저장한다")
    void occurredAtMapsToKstDate(String occurredAt, String expectedDate, String expectedLocal) {
        CommentAccrual request = db.comment(MEMBER_ID, OffsetDateTime.parse(occurredAt));

        assertThat(ledger.accrueComment(request)).isEqualTo(AccrualOutcome.ACCRUED);

        LocalDate date = LocalDate.parse(expectedDate);
        assertThat(db.historyAccrualDate(request.eventId())).isEqualTo(date);
        assertThat(
                        jdbc.sql("SELECT occurred_at FROM point_history WHERE event_id = ?")
                                .param(request.eventId().toString())
                                .query(LocalDateTime.class)
                                .single())
                .isEqualTo(LocalDateTime.parse(expectedLocal));
        assertThat(db.earned(MEMBER_ID, date)).isEqualTo(10);
    }

    @Test
    @DisplayName("트랜잭션 중간(잔액 증가)에서 실패하면 내역과 하루 합계도 남지 않고, 다시 보내면 정상 적립된다")
    void failureAfterHistoryInsertRollsBackEverything() {
        // 잔액을 BIGINT 최댓값 근처로 두면 3단계(balance + 10)에서 MySQL이 범위 초과 오류를 낸다.
        // 1단계 내역 INSERT와 2단계 하루 합계는 이미 실행된 뒤라, 롤백이 세 표 모두에 걸리는지 볼 수 있다.
        long nearMax = Long.MAX_VALUE - 5;
        jdbc.sql(
                        "INSERT INTO point_account (member_id, balance, created_at, updated_at)"
                                + " VALUES (?, ?, NOW(6), NOW(6))")
                .param(MEMBER_ID)
                .param(nearMax)
                .update();
        CommentAccrual request = db.comment(MEMBER_ID, NOON);

        assertThatThrownBy(() -> ledger.accrueComment(request))
                .isInstanceOf(DataAccessException.class);

        assertThat(db.historyCount(MEMBER_ID)).isZero();
        assertThat(db.dailyTotals(MEMBER_ID)).isEmpty();
        assertThat(db.balance(MEMBER_ID)).isEqualTo(nearMax);

        // 원인을 고친 뒤 같은 메시지가 다시 오면(SQS 재전달) 처음 온 것처럼 적립한다.
        jdbc.sql("UPDATE point_account SET balance = 0 WHERE member_id = ?")
                .param(MEMBER_ID)
                .update();
        assertThat(ledger.accrueComment(request)).isEqualTo(AccrualOutcome.ACCRUED);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(10);
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(1);
    }

    @Test
    @DisplayName("eventId나 occurredAt이 없거나 회원, 댓글 ID가 0 이하면 바로 거절하고 아무것도 쓰지 않는다")
    void invalidRequestsAreRejectedBeforeWriting() {
        UUID eventId = UUID.randomUUID();

        assertThatThrownBy(() -> new CommentAccrual(null, MEMBER_ID, 1, NOON))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("eventId");
        assertThatThrownBy(() -> new CommentAccrual(eventId, MEMBER_ID, 1, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("occurredAt");
        assertThatThrownBy(() -> new CommentAccrual(eventId, 0, 1, NOON))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("memberId");
        assertThatThrownBy(() -> new CommentAccrual(eventId, -1, 1, NOON))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("memberId");
        assertThatThrownBy(() -> new CommentAccrual(eventId, MEMBER_ID, 0, NOON))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("commentId");
        assertThatThrownBy(() -> ledger.accrueComment(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("request");

        assertThat(db.totalRows()).isZero();
    }
}
