package com.ikae.snowthing.point.account;

import static com.ikae.snowthing.point.account.LedgerTestSupport.KST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 하루 첫 로그인(출석) 적립 (IKA-232, ADR-4702). 실제 MySQL 시험 스키마에서 하루 한 번과 댓글 상한과의 관계를 본다. */
@SpringBootTest
class DailyLoginAccrualTest {

    private static final long MEMBER_ID = 232L;
    private static final OffsetDateTime MORNING = OffsetDateTime.of(2026, 12, 15, 9, 0, 0, 0, KST);

    @Autowired private PointLedger ledger;
    @Autowired private JdbcClient jdbc;

    private LedgerTestSupport db;

    @BeforeEach
    void setUp() {
        db = new LedgerTestSupport(ledger, jdbc);
        db.clearTables();
    }

    @Test
    @DisplayName("같은 날 두 번 와도 10점 한 번만 적립하고, 내역은 DAILY_LOGIN 한 행이다")
    void oncePerDay() {
        assertThat(ledger.accrueDailyLogin(LoginAccrual.of(MEMBER_ID, MORNING)))
                .isEqualTo(AccrualOutcome.ACCRUED);
        // 다른 서버가 같은 날 저녁에 적재한 요청도 같은 eventId가 된다.
        assertThat(ledger.accrueDailyLogin(LoginAccrual.of(MEMBER_ID, MORNING.plusHours(12))))
                .isEqualTo(AccrualOutcome.DUPLICATE);

        assertThat(db.balance(MEMBER_ID)).isEqualTo(PointLedger.DAILY_LOGIN_POINTS);
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(1);
        assertThat(
                        jdbc.sql(
                                        "SELECT CONCAT(reason, '|', source_type, '|', source_id, '|', accrual_date)"
                                                + " FROM point_history WHERE member_id = ?")
                                .param(MEMBER_ID)
                                .query(String.class)
                                .single())
                .isEqualTo("DAILY_LOGIN|LOGIN|20261215|2026-12-15");
    }

    @Test
    @DisplayName("날짜는 KST로 나눈다. 23:59:59와 다음 날 00:00:00은 서로 다른 출석이다")
    void kstDayBoundary() {
        OffsetDateTime lastSecond = OffsetDateTime.of(2026, 12, 15, 23, 59, 59, 0, KST);
        assertThat(ledger.accrueDailyLogin(LoginAccrual.of(MEMBER_ID, lastSecond)))
                .isEqualTo(AccrualOutcome.ACCRUED);
        assertThat(ledger.accrueDailyLogin(LoginAccrual.of(MEMBER_ID, lastSecond.plusSeconds(1))))
                .isEqualTo(AccrualOutcome.ACCRUED);
        // UTC로 적힌 같은 순간도 KST 날짜로 판정한다(2026-12-15T15:00Z = 12-16 00:00 KST).
        assertThat(
                        ledger.accrueDailyLogin(
                                LoginAccrual.of(
                                        MEMBER_ID, OffsetDateTime.parse("2026-12-15T15:30:00Z"))))
                .isEqualTo(AccrualOutcome.DUPLICATE);

        assertThat(db.balance(MEMBER_ID)).isEqualTo(20);
    }

    @Test
    @DisplayName("댓글로 하루 상한 100점을 채운 날에도 출석 10점은 따로 적립된다. 출석은 상한 표를 건드리지 않는다")
    void notCountedAgainstCommentCap() {
        for (int i = 0; i < 10; i++) {
            ledger.accrueComment(db.comment(MEMBER_ID, MORNING.plusSeconds(i)));
        }
        assertThat(ledger.accrueComment(db.comment(MEMBER_ID, MORNING.plusMinutes(1))))
                .isEqualTo(AccrualOutcome.CAPPED);

        assertThat(ledger.accrueDailyLogin(LoginAccrual.of(MEMBER_ID, MORNING.plusMinutes(2))))
                .isEqualTo(AccrualOutcome.ACCRUED);

        assertThat(db.balance(MEMBER_ID)).isEqualTo(110);
        assertThat(db.earned(MEMBER_ID, LocalDate.of(2026, 12, 15))).isEqualTo(100);
    }

    @Test
    @DisplayName("출석을 먼저 받아도 그날 댓글 상한은 그대로 100점이다")
    void loginFirstDoesNotShrinkCommentCap() {
        ledger.accrueDailyLogin(LoginAccrual.of(MEMBER_ID, MORNING));
        for (int i = 0; i < 10; i++) {
            assertThat(ledger.accrueComment(db.comment(MEMBER_ID, MORNING.plusSeconds(i + 1))))
                    .isEqualTo(AccrualOutcome.ACCRUED);
        }
        assertThat(db.balance(MEMBER_ID)).isEqualTo(110);
    }

    @Test
    @DisplayName("회원과 날짜에서 정해지지 않은 eventId로는 요청을 만들 수 없다")
    void rejectsForeignEventId() {
        assertThatThrownBy(() -> new LoginAccrual(UUID.randomUUID(), MEMBER_ID, MORNING))
                .isInstanceOf(IllegalArgumentException.class);
        // 다른 날의 ID도 안 된다.
        UUID yesterday = LoginAccrual.eventIdFor(MEMBER_ID, LocalDate.of(2026, 12, 14));
        assertThatThrownBy(() -> new LoginAccrual(yesterday, MEMBER_ID, MORNING))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("백엔드와의 계약: DAILY_LOGIN:132:2026-12-15의 이름 기반 UUID는 고정 값이다")
    void eventIdContract() {
        // 백엔드 PointOutboxWriterTest(dailyLoginEventIdContract)가 같은 값을 확인한다.
        assertThat(LoginAccrual.eventIdFor(132L, LocalDate.of(2026, 12, 15)))
                .hasToString("f2b1744a-21ad-3b7b-b6c0-aac926e7b185");
    }

    @Test
    @DisplayName("서버 두 대가 같은 회원의 같은 날 출석을 동시에 20번 보내도 한 번만 적립된다")
    void concurrentDuplicates() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<AccrualOutcome>> futures = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                OffsetDateTime at = MORNING.plusMinutes(i);
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return ledger.accrueDailyLogin(LoginAccrual.of(MEMBER_ID, at));
                                }));
            }
            start.countDown();
            List<AccrualOutcome> outcomes = new ArrayList<>();
            for (Future<AccrualOutcome> future : futures) {
                outcomes.add(future.get());
            }
            assertThat(outcomes).filteredOn(AccrualOutcome.ACCRUED::equals).hasSize(1);
            assertThat(outcomes).filteredOn(AccrualOutcome.DUPLICATE::equals).hasSize(19);
        } finally {
            pool.shutdownNow();
        }
        assertThat(db.balance(MEMBER_ID)).isEqualTo(10);
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(1);
    }
}
