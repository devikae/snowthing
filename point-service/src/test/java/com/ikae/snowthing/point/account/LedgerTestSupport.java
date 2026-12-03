package com.ikae.snowthing.point.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 적립 테스트가 함께 쓰는 조회와 동시 실행 도구. 스프링 빈이 아니라 테스트마다 만든다. */
final class LedgerTestSupport {

    static final ZoneOffset KST = ZoneOffset.ofHours(9);

    /** 동시 테스트 하나가 이 시간 안에 끝나지 않으면 실패로 본다. 멈춘 잠금 대기를 무한히 기다리지 않는다. */
    private static final long TIMEOUT_SECONDS = 120;

    /** 교착이나 잠금 대기 초과로 롤백되면 SQS가 메시지를 다시 주는 것처럼 같은 요청을 다시 처리한다(설계 3장). 그 횟수 상한이다. */
    private static final int MAX_ATTEMPTS = 5;

    private final PointLedger ledger;
    private final JdbcClient jdbc;
    private final AtomicLong nextCommentId = new AtomicLong(1);

    /** 마지막 동시 실행에서 잠금 실패로 다시 처리한 횟수. 보고용이다. */
    private final AtomicInteger lastRetries = new AtomicInteger();

    LedgerTestSupport(PointLedger ledger, JdbcClient jdbc) {
        this.ledger = ledger;
        this.jdbc = jdbc;
    }

    void clearTables() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql("DELETE FROM point_daily_accrual").update();
        jdbc.sql("DELETE FROM point_account").update();
    }

    CommentAccrual comment(long memberId, OffsetDateTime occurredAt) {
        return new CommentAccrual(
                UUID.randomUUID(), memberId, nextCommentId.getAndIncrement(), occurredAt);
    }

    /**
     * 요청을 고정 크기 스레드 풀에서 동시에 처리한다. 모든 작업이 출발 신호를 기다렸다가 함께 시작한다. 잠금 실패는 다시 처리하고, 그 밖의 예외가 하나라도 나면
     * 테스트를 실패시킨다. 결과는 요청 순서대로 돌려준다.
     */
    List<AccrualOutcome> runConcurrently(List<CommentAccrual> requests, int threads)
            throws InterruptedException {
        lastRetries.set(0);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<AccrualOutcome>> futures = new ArrayList<>();
            for (CommentAccrual request : requests) {
                futures.add(pool.submit(() -> accrueWithRedelivery(start, request)));
            }
            start.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            List<AccrualOutcome> outcomes = new ArrayList<>();
            for (Future<AccrualOutcome> future : futures) {
                try {
                    outcomes.add(
                            future.get(
                                    Math.max(1, deadline - System.nanoTime()),
                                    TimeUnit.NANOSECONDS));
                } catch (ExecutionException e) {
                    fail("동시 적립 중 스레드가 예외를 던졌다", e.getCause());
                } catch (java.util.concurrent.TimeoutException e) {
                    fail("동시 적립이 " + TIMEOUT_SECONDS + "초 안에 끝나지 않았다");
                }
            }
            System.out.printf(
                    "concurrent accrual: requests=%d threads=%d retries=%d%n",
                    requests.size(), threads, lastRetries.get());
            return outcomes;
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private AccrualOutcome accrueWithRedelivery(CountDownLatch start, CommentAccrual request)
            throws InterruptedException {
        start.await();
        for (int attempt = 1; ; attempt++) {
            try {
                return ledger.accrueComment(request);
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                lastRetries.incrementAndGet();
            }
        }
    }

    int lastRetries() {
        return lastRetries.get();
    }

    static Map<AccrualOutcome, Long> count(List<AccrualOutcome> outcomes) {
        return outcomes.stream()
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    long balance(long memberId) {
        return jdbc.sql("SELECT COALESCE(SUM(balance), 0) FROM point_account WHERE member_id = ?")
                .param(memberId)
                .query(Long.class)
                .single();
    }

    long accountRows(long memberId) {
        return jdbc.sql("SELECT COUNT(*) FROM point_account WHERE member_id = ?")
                .param(memberId)
                .query(Long.class)
                .single();
    }

    long historyCount(long memberId) {
        return jdbc.sql("SELECT COUNT(*) FROM point_history WHERE member_id = ?")
                .param(memberId)
                .query(Long.class)
                .single();
    }

    long historySum(long memberId) {
        return jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM point_history WHERE member_id = ?")
                .param(memberId)
                .query(Long.class)
                .single();
    }

    Integer historyAmount(UUID eventId) {
        return jdbc.sql("SELECT amount FROM point_history WHERE event_id = ?")
                .param(eventId.toString())
                .query(Integer.class)
                .optional()
                .orElse(null);
    }

    LocalDate historyAccrualDate(UUID eventId) {
        return jdbc.sql("SELECT accrual_date FROM point_history WHERE event_id = ?")
                .param(eventId.toString())
                .query(LocalDate.class)
                .single();
    }

    long earned(long memberId, LocalDate date) {
        return jdbc.sql(
                        "SELECT COALESCE(SUM(earned), 0) FROM point_daily_accrual"
                                + " WHERE member_id = ? AND accrual_date = ?")
                .param(memberId)
                .param(date)
                .query(Long.class)
                .single();
    }

    long earnedTotal(long memberId) {
        return jdbc.sql(
                        "SELECT COALESCE(SUM(earned), 0) FROM point_daily_accrual WHERE member_id = ?")
                .param(memberId)
                .query(Long.class)
                .single();
    }

    /** 회원의 하루 합계를 날짜순으로 돌려준다. */
    Map<LocalDate, Integer> dailyTotals(long memberId) {
        return jdbc
                .sql(
                        "SELECT accrual_date, earned FROM point_daily_accrual WHERE member_id = ?"
                                + " ORDER BY accrual_date")
                .param(memberId)
                .query(
                        (rs, rowNum) ->
                                Map.entry(
                                        rs.getObject("accrual_date", LocalDate.class),
                                        rs.getInt("earned")))
                .list()
                .stream()
                .collect(
                        Collectors.toMap(
                                Map.Entry::getKey,
                                Map.Entry::getValue,
                                (a, b) -> a,
                                java.util.TreeMap::new));
    }

    /** 한 회원의 세 표 상태를 문자열로 찍는다. 다른 회원의 적립이 이 회원을 건드렸는지 비교할 때 쓴다. */
    String snapshot(long memberId) {
        String account =
                jdbc.sql(
                                "SELECT CONCAT(balance, '|', created_at, '|', updated_at) FROM point_account"
                                        + " WHERE member_id = ?")
                        .param(memberId)
                        .query(String.class)
                        .optional()
                        .orElse("none");
        List<String> history =
                jdbc.sql(
                                "SELECT CONCAT(history_id, '|', event_id, '|', amount, '|', accrual_date)"
                                        + " FROM point_history WHERE member_id = ? ORDER BY history_id")
                        .param(memberId)
                        .query(String.class)
                        .list();
        List<String> daily =
                jdbc.sql(
                                "SELECT CONCAT(accrual_date, '|', earned) FROM point_daily_accrual"
                                        + " WHERE member_id = ? ORDER BY accrual_date")
                        .param(memberId)
                        .query(String.class)
                        .list();
        return "account=" + account + " history=" + history + " daily=" + daily;
    }

    long totalRows() {
        return jdbc.sql(
                        "SELECT (SELECT COUNT(*) FROM point_history)"
                                + " + (SELECT COUNT(*) FROM point_daily_accrual)"
                                + " + (SELECT COUNT(*) FROM point_account)")
                .query(Long.class)
                .single();
    }
}
