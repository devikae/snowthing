package com.ikae.snowthing.global.security;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.IntStream;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Store;

/**
 * 같은 시나리오를 MySQL 저장소와 Redis 저장소에 똑같이 돌려 두 구현의 뜻이 같은지 본다(IKA-133). Redis는 로컬 docker compose redis
 * 프로필이나 CI가 띄운 컨테이너를 쓴다.
 */
@SpringBootTest
class SharedRequestLimiterIntegrationTest {
    @Autowired MysqlRequestBudgetStore mysqlStore;
    @Autowired RedisRequestBudgetStore redisStore;
    @Autowired StringRedisTemplate redis;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    private String prefix;

    @BeforeEach
    void setup() {
        prefix = "budget-test-" + UUID.randomUUID();
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS request_budget_window (budget_key VARCHAR(100) PRIMARY KEY,used_count INT NOT NULL,expires_at_millis BIGINT NOT NULL)");
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM request_budget_window WHERE budget_key LIKE ?", prefix + "%");
        var keys = redis.keys(RedisRequestBudgetStore.KEY_PREFIX + prefix + "*");
        if (keys != null && !keys.isEmpty()) redis.delete(keys);
    }

    private SharedRequestLimiter limiter(Store store) {
        return new SharedRequestLimiter(mysqlStore, redisStore, store, System::nanoTime);
    }

    /** 저장소에 남은 쓴 횟수. 창이 없으면 0. */
    private int used(Store store, String key) {
        if (store == Store.REDIS) {
            String value = redis.opsForValue().get(RedisRequestBudgetStore.redisKey(key));
            return value == null ? 0 : Integer.parseInt(value);
        }
        var rows =
                jdbc.queryForList(
                        "SELECT used_count FROM request_budget_window WHERE budget_key=?",
                        Integer.class,
                        key);
        return rows.isEmpty() ? 0 : rows.getFirst();
    }

    /** 창이 끝난 것처럼 만든다. MySQL은 만료 시각을 0으로, Redis는 키를 지운다(TTL이 다 된 키와 같다). */
    private void expire(Store store, String key) {
        if (store == Store.REDIS) {
            redis.delete(RedisRequestBudgetStore.redisKey(key));
        } else {
            jdbc.update(
                    "UPDATE request_budget_window SET expires_at_millis=0 WHERE budget_key=?", key);
        }
    }

    private List<Limit> limits() {
        return List.of(
                new Limit(prefix + ":hour", 5, Duration.ofHours(1)),
                new Limit(prefix + ":day", 12, Duration.ofDays(1)));
    }

    private long concurrent(SharedRequestLimiter limiter, List<Limit> limits, int count)
            throws Exception {
        try (var executor = Executors.newFixedThreadPool(16)) {
            var start = new CountDownLatch(1);
            var tasks =
                    IntStream.range(0, count)
                            .mapToObj(
                                    i ->
                                            (Callable<Boolean>)
                                                    () -> {
                                                        start.await();
                                                        return limiter.acquire(limits).allowed();
                                                    })
                            .toList();
            var futures = tasks.stream().map(executor::submit).toList();
            start.countDown();
            long allowed = 0;
            for (var result : futures) if (result.get()) allowed++;
            return allowed;
        }
    }

    /**
     * 동시에 보내도 상한을 넘지 않고, 거절된 요청이 횟수를 쓰지 않아 남은 자리를 모두 쓸 수 있는지 본다.
     *
     * <p>Redis는 상한마다 먼저 올리고 거절되면 되돌린다. 되돌리기 전의 짧은 사이에 다른 요청이 더 거절될 수 있어, 동시 요청 중 통과한 수는 상한보다 적을 수
     * 있다. 모두 끝난 뒤 하나씩 보내면 남은 자리만큼 정확히 통과해야 한다.
     */
    private void assertWindowAdmits(
            Store store, SharedRequestLimiter limiter, int count, int expected) throws Exception {
        long allowed = concurrent(limiter, limits(), count);
        if (store == Store.MYSQL) {
            assertThat(allowed).isEqualTo(expected);
        }
        assertThat(allowed).isLessThanOrEqualTo(expected);
        for (long i = allowed; i < expected; i++) {
            assertThat(limiter.acquire(limits()).allowed()).isTrue();
        }
        assertThat(limiter.acquire(limits()).allowed()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void concurrentNodesShareAtomicWindowsAndRejectsDoNotSpendDailyBudget(Store store)
            throws Exception {
        var limiter = limiter(store);
        assertWindowAdmits(store, limiter, 20, 5);
        assertThat(used(store, prefix + ":day")).isEqualTo(5);
        var replacement = limiter(store);
        assertThat(replacement.acquire(limits()).retryAfterSeconds()).isPositive();
        expire(store, prefix + ":hour");
        assertWindowAdmits(store, limiter, 10, 5);
        expire(store, prefix + ":hour");
        assertWindowAdmits(store, limiter, 10, 2);
        assertThat(used(store, prefix + ":day")).isEqualTo(12);
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void manyConcurrentRequestsNeverExceedTheCap(Store store) throws Exception {
        var limiter = limiter(store);
        var cap = List.of(new Limit(prefix + ":burst", 10, Duration.ofMinutes(5)));
        assertThat(concurrent(limiter, cap, 200)).isEqualTo(10);
        assertThat(used(store, prefix + ":burst")).isEqualTo(10);
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void globalDenialIsReportedWithoutSpendingAccountBudget(Store store) {
        var limiter = limiter(store);
        var budgets =
                List.of(
                        new Limit(prefix + ":account", 10, Duration.ofHours(1)),
                        new Limit(prefix + ":global:hour", 1, Duration.ofHours(1)));
        assertThat(limiter.acquire(budgets).allowed()).isTrue();
        var denied = limiter.acquire(budgets);
        assertThat(denied.available()).isTrue();
        assertThat(denied.deniedKey()).isEqualTo(prefix + ":global:hour");
        assertThat(denied.retryAfterSeconds()).isBetween(3599L, 3600L);
        assertThat(used(store, prefix + ":account")).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void multiLimitAcquireIsAllOrNothing(Store store) {
        var limiter = limiter(store);
        var small = new Limit(prefix + ":a-small", 1, Duration.ofHours(1));
        var large = new Limit(prefix + ":b-large", 100, Duration.ofHours(1));
        assertThat(limiter.acquire(List.of(small)).allowed()).isTrue();

        // 순서를 바꿔 넘겨도 키 순서로 정렬해 같은 결과다. 작은 상한이 차 있으니 큰 상한도 쓰지 않는다.
        for (int i = 0; i < 3; i++) {
            var denied = limiter.acquire(List.of(large, small));
            assertThat(denied.allowed()).isFalse();
            assertThat(denied.deniedKey()).isEqualTo(small.key());
        }
        assertThat(used(store, large.key())).isZero();
        assertThat(used(store, small.key())).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void windowExpiryStartsANewWindow(Store store) throws Exception {
        var limiter = limiter(store);
        var shortWindow = List.of(new Limit(prefix + ":short", 2, Duration.ofMillis(800)));
        assertThat(limiter.acquire(shortWindow).allowed()).isTrue();
        assertThat(limiter.acquire(shortWindow).allowed()).isTrue();
        var denied = limiter.acquire(shortWindow);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(1);

        Thread.sleep(1_000);

        assertThat(limiter.acquire(shortWindow).allowed()).isTrue();
        assertThat(used(store, prefix + ":short")).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void slidingWindowIsExtendedByEachAllowedAttempt(Store store) throws Exception {
        var limiter = limiter(store);
        var sliding = List.of(new Limit(prefix + ":sliding", 3, Duration.ofMillis(900), true));
        assertThat(limiter.acquire(sliding).allowed()).isTrue();
        Thread.sleep(600);
        // 고정 창이면 300ms 뒤 끝나지만, 허용될 때마다 900ms로 다시 늘어난다.
        assertThat(limiter.acquire(sliding).allowed()).isTrue();
        Thread.sleep(600);
        assertThat(limiter.acquire(sliding).allowed()).isTrue();
        assertThat(used(store, prefix + ":sliding")).isEqualTo(3);
        assertThat(limiter.acquire(sliding).allowed()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void refundGivesBackOneAttemptAndKeepsTheWindowEnd(Store store) throws Exception {
        var limiter = limiter(store);
        var key = prefix + ":refund";
        var cap = List.of(new Limit(key, 2, Duration.ofMillis(1_500)));
        assertThat(limiter.acquire(cap).allowed()).isTrue();
        assertThat(limiter.acquire(cap).allowed()).isTrue();
        assertThat(limiter.acquire(cap).allowed()).isFalse();

        limiter.refund(key);
        assertThat(used(store, key)).isEqualTo(1);
        assertThat(limiter.acquire(cap).allowed()).isTrue();

        limiter.refund(key);
        limiter.refund(key);
        limiter.refund(key);
        assertThat(used(store, key)).isZero();

        // 돌려줘도 창의 끝은 그대로라 원래 만료 시각에 새 창이 열린다.
        Thread.sleep(1_700);
        assertThat(limiter.acquire(cap).allowed()).isTrue();
        assertThat(used(store, key)).isEqualTo(1);

        limiter.refund(prefix + ":missing");
        assertThat(used(store, prefix + ":missing")).isZero();
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void resetClearsTheWindow(Store store) {
        var limiter = limiter(store);
        var key = prefix + ":reset";
        var cap = List.of(new Limit(key, 1, Duration.ofHours(1)));
        assertThat(limiter.acquire(cap).allowed()).isTrue();
        assertThat(limiter.acquire(cap).allowed()).isFalse();

        limiter.reset(key);

        assertThat(used(store, key)).isZero();
        assertThat(limiter.acquire(cap).allowed()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void concurrentRejectionsGiveBackEveryWindowTheyTouched(Store store) throws Exception {
        var limiter = limiter(store);
        var small = new Limit(prefix + ":a-small", 1, Duration.ofHours(1));
        var large = new Limit(prefix + ":b-large", 1_000, Duration.ofHours(1));
        assertThat(limiter.acquire(List.of(small)).allowed()).isTrue();

        assertThat(concurrent(limiter, List.of(small, large), 200)).isZero();

        assertThat(used(store, small.key())).isEqualTo(1);
        assertThat(used(store, large.key())).isZero();
    }

    @ParameterizedTest
    @EnumSource(Store.class)
    void rejectedAttemptsDoNotExtendASlidingWindow(Store store) throws Exception {
        var limiter = limiter(store);
        var sliding = List.of(new Limit(prefix + ":locked", 1, Duration.ofMillis(1_500), true));
        assertThat(limiter.acquire(sliding).allowed()).isTrue();
        Thread.sleep(800);
        assertThat(limiter.acquire(sliding).allowed()).isFalse();
        Thread.sleep(900);
        // 거절이 창을 늘렸다면 아직 600ms가 남아 있다.
        assertThat(limiter.acquire(sliding).allowed()).isTrue();
    }

    /** INCR 직후 연결이 끊겨 만료 없이 남은 키가 사용자를 영원히 막지 않아야 한다. */
    @Test
    void redisKeyLeftWithoutExpiryGetsOneFromTheNextRequest() {
        var limiter = limiter(Store.REDIS);
        var key = prefix + ":no-ttl";
        var redisKey = RedisRequestBudgetStore.redisKey(key);
        redis.opsForValue().set(redisKey, "5");
        assertThat(redis.getExpire(redisKey)).isEqualTo(-1);

        var denied = limiter.acquire(List.of(new Limit(key, 5, Duration.ofMinutes(10))));

        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isBetween(599L, 600L);
        assertThat(redis.getExpire(redisKey, TimeUnit.MILLISECONDS)).isBetween(590_000L, 600_000L);
        assertThat(used(Store.REDIS, key)).isEqualTo(5);
    }

    @Test
    void redisRefundOfAMissingWindowLeavesNoNegativeOrPermanentKey() {
        var limiter = limiter(Store.REDIS);
        var key = prefix + ":gone";

        limiter.refund(key);

        assertThat(used(Store.REDIS, key)).isZero();
        assertThat(redis.getExpire(RedisRequestBudgetStore.redisKey(key))).isNotEqualTo(-1);
    }

    @Test
    void redisKeysUsePrefixAndExpireOnTheirOwn() {
        var limiter = limiter(Store.REDIS);
        var key = prefix + ":ttl";
        assertThat(limiter.acquire(List.of(new Limit(key, 3, Duration.ofMinutes(10)))).allowed())
                .isTrue();
        Long ttl = redis.getExpire(RedisRequestBudgetStore.redisKey(key), TimeUnit.MILLISECONDS);
        assertThat(RedisRequestBudgetStore.redisKey(key)).startsWith("rate-limit:");
        assertThat(ttl).isBetween(590_000L, 600_000L);
    }

    @Test
    void unavailableStoreCannotEnableUnlimitedFallback() {
        var unavailable = org.mockito.Mockito.mock(JdbcTemplate.class);
        org.mockito.Mockito.when(
                        unavailable.queryForObject(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq(Long.class)))
                .thenThrow(
                        new org.springframework.dao.DataAccessResourceFailureException("fixture"));
        var mysqlDown = new MysqlRequestBudgetStore(unavailable, manager);
        assertThat(
                        new SharedRequestLimiter(
                                        mysqlDown, redisStore, Store.MYSQL, System::nanoTime)
                                .acquire(limits())
                                .available())
                .isFalse();
    }

    @Test
    void cleanupRemovesMoreThanOneBatchOfExpiredWindows() {
        jdbc.batchUpdate(
                "INSERT INTO request_budget_window(budget_key,used_count,expires_at_millis) VALUES(?,1,1)",
                IntStream.range(0, 1205)
                        .mapToObj(i -> new Object[] {"test:cleanup:" + i})
                        .toList());
        jdbc.update(
                "INSERT INTO request_budget_window(budget_key,used_count,expires_at_millis) VALUES('test:cleanup:alive',1,?)",
                System.currentTimeMillis() + 3_600_000L);

        mysqlStore.removeExpiredWindows();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM request_budget_window WHERE budget_key LIKE 'test:cleanup:%'",
                                Integer.class))
                .isEqualTo(1);
        jdbc.update("DELETE FROM request_budget_window WHERE budget_key LIKE 'test:cleanup:%'");
    }
}
