package com.ikae.snowthing.point.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 실제 MySQL 시험 스키마에서 적립 트랜잭션을 확인한다. 중복과 상한 판정이 InnoDB 잠금과 영향 행 수에 기대므로 가짜 DB로는 검증할 수 없다. */
@SpringBootTest
class PointLedgerTest {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final long MEMBER_ID = 7L;
    private static final OffsetDateTime NOON = OffsetDateTime.of(2026, 12, 1, 12, 0, 0, 0, KST);

    @Autowired private PointLedger ledger;
    @Autowired private JdbcClient jdbc;

    private long nextCommentId = 1;

    @BeforeEach
    void clearTables() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql("DELETE FROM point_daily_accrual").update();
        jdbc.sql("DELETE FROM point_account").update();
    }

    @Test
    void sameEventTwiceAccruesOnce() {
        CommentAccrual request = comment(NOON);

        assertThat(ledger.accrueComment(request)).isEqualTo(AccrualOutcome.ACCRUED);
        assertThat(ledger.accrueComment(request)).isEqualTo(AccrualOutcome.DUPLICATE);

        assertThat(balance()).isEqualTo(10);
        assertThat(historyCount()).isEqualTo(1);
        assertThat(earned(NOON.toLocalDate())).isEqualTo(10);
    }

    @Test
    void sameEventDeliveredConcurrentlyAccruesOnce() throws Exception {
        CommentAccrual request = comment(NOON);

        List<AccrualOutcome> outcomes = runConcurrently(List.of(request, request));

        assertThat(outcomes)
                .containsExactlyInAnyOrder(AccrualOutcome.ACCRUED, AccrualOutcome.DUPLICATE);
        assertThat(balance()).isEqualTo(10);
        assertThat(historyCount()).isEqualTo(1);
    }

    @Test
    void hundredConcurrentEventsKeepBalanceExactAndRespectDailyCap() throws Exception {
        List<CommentAccrual> requests = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            requests.add(comment(NOON.plusSeconds(i)));
        }

        Map<AccrualOutcome, Long> counts =
                runConcurrently(requests).stream()
                        .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

        assertThat(counts)
                .containsEntry(AccrualOutcome.ACCRUED, 10L)
                .containsEntry(AccrualOutcome.CAPPED, 90L)
                .doesNotContainKey(AccrualOutcome.DUPLICATE);
        assertThat(balance()).isEqualTo(PointLedger.DAILY_CAP);
        assertThat(earned(NOON.toLocalDate())).isEqualTo(PointLedger.DAILY_CAP);
        // 상한에 걸린 이벤트도 0점 내역으로 남고, 내역 합계가 잔액과 같다.
        assertThat(historyCount()).isEqualTo(100);
        assertThat(historySum()).isEqualTo(PointLedger.DAILY_CAP);
    }

    @Test
    void cappedEventRedeliveredIsDuplicateEvenOnAnotherDay() {
        for (int i = 0; i < 10; i++) {
            ledger.accrueComment(comment(NOON.plusSeconds(i)));
        }
        CommentAccrual capped = comment(NOON.plusMinutes(1));
        assertThat(ledger.accrueComment(capped)).isEqualTo(AccrualOutcome.CAPPED);

        // 같은 메시지가 다음 날 다시 와도 날짜는 occurredAt 기준이고, 0점 내역이 있어 다시 적립하지 않는다.
        assertThat(ledger.accrueComment(capped)).isEqualTo(AccrualOutcome.DUPLICATE);
        assertThat(balance()).isEqualTo(100);
    }

    @Test
    void capResetsOnNextDay() {
        for (int i = 0; i < 11; i++) {
            ledger.accrueComment(comment(NOON.plusSeconds(i)));
        }
        OffsetDateTime nextDay = NOON.plusDays(1);

        assertThat(ledger.accrueComment(comment(nextDay))).isEqualTo(AccrualOutcome.ACCRUED);

        assertThat(balance()).isEqualTo(110);
        assertThat(earned(NOON.toLocalDate())).isEqualTo(100);
        assertThat(earned(nextDay.toLocalDate())).isEqualTo(10);
    }

    @Test
    void accrualDateFollowsKstNotUtc() {
        // 2026-11-30 23:59:59 KST에 상한까지 채운다. UTC 오프셋으로 보내도 KST 날짜로 센다.
        OffsetDateTime lastSecondKst = OffsetDateTime.of(2026, 11, 30, 23, 59, 59, 0, KST);
        for (int i = 0; i < 10; i++) {
            ledger.accrueComment(comment(lastSecondKst.withOffsetSameInstant(ZoneOffset.UTC)));
        }
        // 2026-11-30T15:00Z는 UTC로는 11월 30일이지만 KST로는 12월 1일 0시다. 새 날의 상한으로 센다.
        OffsetDateTime midnightKstInUtc =
                OffsetDateTime.of(2026, 11, 30, 15, 0, 0, 0, ZoneOffset.UTC);

        assertThat(ledger.accrueComment(comment(midnightKstInUtc)))
                .isEqualTo(AccrualOutcome.ACCRUED);
        assertThat(ledger.accrueComment(comment(lastSecondKst))).isEqualTo(AccrualOutcome.CAPPED);

        assertThat(earned(LocalDate.of(2026, 11, 30))).isEqualTo(100);
        assertThat(earned(LocalDate.of(2026, 12, 1))).isEqualTo(10);
        assertThat(balance()).isEqualTo(110);
    }

    private CommentAccrual comment(OffsetDateTime occurredAt) {
        return new CommentAccrual(UUID.randomUUID(), MEMBER_ID, nextCommentId++, occurredAt);
    }

    /**
     * 요청을 동시에 처리한다. 교착이나 잠금 대기 초과로 롤백되면 SQS가 메시지를 다시 주는 것처럼 같은 요청을 다시 처리한다. 설계 3장에서 정한 실패 처리와 같다.
     */
    private List<AccrualOutcome> runConcurrently(List<CommentAccrual> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger retries = new AtomicInteger();
        try {
            List<Future<AccrualOutcome>> futures = new ArrayList<>();
            for (CommentAccrual request : requests) {
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    for (int attempt = 1; ; attempt++) {
                                        try {
                                            return ledger.accrueComment(request);
                                        } catch (PessimisticLockingFailureException e) {
                                            if (attempt >= 5) {
                                                throw e;
                                            }
                                            retries.incrementAndGet();
                                        }
                                    }
                                }));
            }
            start.countDown();
            List<AccrualOutcome> outcomes = new ArrayList<>();
            for (Future<AccrualOutcome> future : futures) {
                outcomes.add(future.get(60, TimeUnit.SECONDS));
            }
            System.out.println("concurrent accrual retries after lock failure: " + retries.get());
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private long balance() {
        return jdbc.sql("SELECT COALESCE(SUM(balance), 0) FROM point_account WHERE member_id = ?")
                .param(MEMBER_ID)
                .query(Long.class)
                .single();
    }

    private long historyCount() {
        return jdbc.sql("SELECT COUNT(*) FROM point_history WHERE member_id = ?")
                .param(MEMBER_ID)
                .query(Long.class)
                .single();
    }

    private long historySum() {
        return jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM point_history WHERE member_id = ?")
                .param(MEMBER_ID)
                .query(Long.class)
                .single();
    }

    private long earned(LocalDate date) {
        return jdbc.sql(
                        "SELECT COALESCE(SUM(earned), 0) FROM point_daily_accrual"
                                + " WHERE member_id = ? AND accrual_date = ?")
                .param(MEMBER_ID)
                .param(date)
                .query(Long.class)
                .single();
    }
}
