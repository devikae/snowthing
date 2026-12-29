package com.ikae.snowthing.global.lock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.global.lock.DistributedLock.Attempt;
import com.ikae.snowthing.global.lock.DistributedLock.Outcome;
import com.ikae.snowthing.support.StandaloneRedis;

/** 레디스 잠금이 한 곳만 잡히고, 만료되면 다른 곳이 잡고, 남의 잠금은 풀지 않는지 본다 (IKA-231, ADR-4604). */
class RedisDistributedLockTest {

    private static final Duration TTL = Duration.ofSeconds(10);

    private final String name = "test-lock-" + UUID.randomUUID();
    private StandaloneRedis redis;
    private RedisDistributedLock serverA;
    private RedisDistributedLock serverB;

    @BeforeEach
    void setUp() {
        redis = StandaloneRedis.open();
        serverA = new RedisDistributedLock(redis.template());
        serverB = new RedisDistributedLock(redis.template());
    }

    @AfterEach
    void tearDown() {
        try {
            redis.template().delete(RedisDistributedLock.redisKey(name));
        } finally {
            redis.close();
        }
    }

    @Test
    void onlyOneServerHoldsTheLockUntilReleased() {
        try (Attempt a = serverA.tryAcquire(name, TTL)) {
            assertThat(a.outcome()).isEqualTo(Outcome.ACQUIRED);
            try (Attempt b = serverB.tryAcquire(name, TTL)) {
                assertThat(b.outcome()).isEqualTo(Outcome.HELD_ELSEWHERE);
            }
            assertThat(redis.template().getExpire(RedisDistributedLock.redisKey(name)))
                    .isBetween(1L, TTL.toSeconds());
        }
        try (Attempt b = serverB.tryAcquire(name, TTL)) {
            assertThat(b.outcome()).isEqualTo(Outcome.ACQUIRED);
        }
        assertThat(redis.template().hasKey(RedisDistributedLock.redisKey(name))).isFalse();
    }

    @Test
    void expiredLeaseLetsAnotherServerInAndItsLateReleaseKeepsTheNewLock() throws Exception {
        Attempt slow = serverA.tryAcquire(name, Duration.ofMillis(200));
        assertThat(slow.outcome()).isEqualTo(Outcome.ACQUIRED);

        Thread.sleep(400);
        Attempt next = serverB.tryAcquire(name, TTL);
        assertThat(next.outcome()).isEqualTo(Outcome.ACQUIRED);

        // A가 늦게 끝나 푼다. 값이 B의 토큰이므로 지우지 않는다.
        slow.close();
        assertThat(redis.template().hasKey(RedisDistributedLock.redisKey(name))).isTrue();
        try (Attempt third = serverA.tryAcquire(name, TTL)) {
            assertThat(third.outcome()).isEqualTo(Outcome.HELD_ELSEWHERE);
        }

        next.close();
        assertThat(redis.template().hasKey(RedisDistributedLock.redisKey(name))).isFalse();
    }

    @Test
    void closingTwiceReleasesOnce() {
        Attempt a = serverA.tryAcquire(name, TTL);
        a.close();
        try (Attempt b = serverB.tryAcquire(name, TTL)) {
            assertThat(b.outcome()).isEqualTo(Outcome.ACQUIRED);
            a.close();
            assertThat(redis.template().hasKey(RedisDistributedLock.redisKey(name))).isTrue();
        }
    }

    @Test
    void callExclusivelyWaitsForTheHolderThenRuns() throws Exception {
        Attempt held = serverA.tryAcquire(name, TTL);
        Thread releaser =
                Thread.ofVirtual()
                        .start(
                                () -> {
                                    try {
                                        Thread.sleep(300);
                                    } catch (InterruptedException ignored) {
                                        Thread.currentThread().interrupt();
                                    }
                                    held.close();
                                });

        long started = System.nanoTime();
        String result =
                serverB.callExclusively(
                        name, TTL, Duration.ofSeconds(5), () -> "loaded", () -> "busy");
        long waitedMs = (System.nanoTime() - started) / 1_000_000;
        releaser.join();

        assertThat(result).isEqualTo("loaded");
        assertThat(waitedMs).isBetween(250L, 2_000L);
        assertThat(redis.template().hasKey(RedisDistributedLock.redisKey(name))).isFalse();
    }

    @Test
    void callExclusivelyWithoutWaitSkipsWhenHeld() {
        AtomicInteger calls = new AtomicInteger();
        try (Attempt held = serverA.tryAcquire(name, TTL)) {
            String result =
                    serverB.callExclusively(
                            name,
                            TTL,
                            Duration.ZERO,
                            () -> {
                                calls.incrementAndGet();
                                return "loaded";
                            },
                            () -> "busy");
            assertThat(result).isEqualTo("busy");
        }
        assertThat(calls).hasValue(0);
    }

    @Test
    void loaderFailureStillReleases() {
        assertThatCode(
                        () ->
                                serverA.callExclusively(
                                        name,
                                        TTL,
                                        Duration.ZERO,
                                        () -> {
                                            throw new IllegalStateException("origin down");
                                        },
                                        () -> null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(redis.template().hasKey(RedisDistributedLock.redisKey(name))).isFalse();
    }

    @Test
    void redisDownFailsOpenAndBacksOff() {
        try (StandaloneRedis down = StandaloneRedis.unreachable()) {
            RedisDistributedLock broken = new RedisDistributedLock(down.template());
            AtomicInteger calls = new AtomicInteger();

            for (int i = 0; i < 3; i++) {
                String result =
                        broken.callExclusively(
                                name,
                                TTL,
                                Duration.ofSeconds(5),
                                () -> "loaded-" + calls.incrementAndGet(),
                                () -> "busy");
                assertThat(result).startsWith("loaded-");
            }
            assertThat(calls).hasValue(3);

            // 실패 뒤 30초 동안은 레디스에 묻지 않고 바로 UNAVAILABLE이다.
            long started = System.nanoTime();
            try (Attempt attempt = broken.tryAcquire(name, TTL)) {
                assertThat(attempt.outcome()).isEqualTo(Outcome.UNAVAILABLE);
            }
            assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(50);
        }
    }

    @Test
    void noneAlwaysAcquires() {
        try (Attempt a = DistributedLock.NONE.tryAcquire(name, TTL);
                Attempt b = DistributedLock.NONE.tryAcquire(name, TTL)) {
            assertThat(a.outcome()).isEqualTo(Outcome.ACQUIRED);
            assertThat(b.outcome()).isEqualTo(Outcome.ACQUIRED);
        }
    }
}
