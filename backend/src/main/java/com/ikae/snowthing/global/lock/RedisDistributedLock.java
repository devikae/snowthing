package com.ikae.snowthing.global.lock;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.types.Expiration;

import lombok.extern.slf4j.Slf4j;

/**
 * 레디스 잠금 (IKA-231, ADR-4604). 단일 레디스 노드에 {@code SET lock:{name} 토큰 NX PX ttl}로 잡는다.
 *
 * <ul>
 *   <li>토큰은 잡을 때마다 새로 만든 임의값이다. 풀 때는 Lua 스크립트가 값이 내 토큰일 때만 지운다. 내 잠금이 만료되고 다른 서버가 새로 잡았으면 그 잠금은
 *       건드리지 않는다.
 *   <li>레디스가 실패하면 {@link DistributedLock.Outcome#UNAVAILABLE}을 돌려준다. 부르는 쪽은 잠금 없이 진행한다. 그 뒤 {@link
 *       #REDIS_BACKOFF} 동안은 레디스에 묻지 않는다. 죽은 레디스 때문에 수집마다 명령 시간 초과(200ms)를 기다리지 않게 하기 위해서다. 글로벌
 *       캐시({@code TieredGlobalCache})와 같은 방식이다.
 *   <li>경고 로그는 {@link #WARN_INTERVAL}에 한 번만 남기고 그 사이 실패 수를 함께 적는다.
 *   <li>풀기는 장애 대기 중에도 시도한다. 실패하면 ttl이 지나 저절로 풀린다.
 * </ul>
 */
@Slf4j
public class RedisDistributedLock implements DistributedLock {

    static final String KEY_PREFIX = "lock:";
    static final Duration REDIS_BACKOFF = Duration.ofSeconds(30);
    static final Duration WARN_INTERVAL = Duration.ofMinutes(1);

    /** 값이 내 토큰일 때만 지운다. GET과 DEL 사이에 다른 명령이 끼지 않는다. */
    private static final RedisScript<Long> RELEASE =
            new DefaultRedisScript<>(
                    "if redis.call('GET', KEYS[1]) == ARGV[1] then "
                            + "return redis.call('DEL', KEYS[1]) end "
                            + "return 0",
                    Long.class);

    private final StringRedisTemplate redis;
    private final LongSupplier nanoTime;
    private volatile long redisSkipUntil;
    private final AtomicLong nextWarnAt;
    private final AtomicLong suppressedFailures = new AtomicLong();

    public RedisDistributedLock(StringRedisTemplate redis) {
        this(redis, System::nanoTime);
    }

    RedisDistributedLock(StringRedisTemplate redis, LongSupplier nanoTime) {
        this.redis = redis;
        this.nanoTime = nanoTime;
        long now = nanoTime.getAsLong();
        this.redisSkipUntil = now;
        this.nextWarnAt = new AtomicLong(now);
    }

    static String redisKey(String name) {
        return KEY_PREFIX + name;
    }

    @Override
    public Attempt tryAcquire(String name, Duration ttl) {
        if (nanoTime.getAsLong() - redisSkipUntil < 0) {
            return Attempt.UNAVAILABLE;
        }
        String key = redisKey(name);
        String token = UUID.randomUUID().toString();
        try {
            Boolean acquired =
                    redis.opsForValue()
                            .setIfAbsent(
                                    key,
                                    token,
                                    Expiration.milliseconds(Math.max(1, ttl.toMillis())));
            return Boolean.TRUE.equals(acquired) ? new Lease(key, token) : Attempt.HELD_ELSEWHERE;
        } catch (RuntimeException exception) {
            onRedisFailure("acquire", exception);
            return Attempt.UNAVAILABLE;
        }
    }

    private void release(String key, String token) {
        try {
            redis.execute(RELEASE, List.of(key), token);
        } catch (RuntimeException exception) {
            onRedisFailure("release", exception);
        }
    }

    private void onRedisFailure(String operation, RuntimeException exception) {
        long now = nanoTime.getAsLong();
        redisSkipUntil = now + REDIS_BACKOFF.toNanos();
        long warnAt = nextWarnAt.get();
        if (now - warnAt >= 0 && nextWarnAt.compareAndSet(warnAt, now + WARN_INTERVAL.toNanos())) {
            log.warn(
                    "distributed lock: redis {} failed, running without lock for {}s (failures since last warning: {}): {}: {}",
                    operation,
                    REDIS_BACKOFF.toSeconds(),
                    suppressedFailures.getAndSet(0),
                    exception.getClass().getSimpleName(),
                    exception.getMessage());
        } else {
            suppressedFailures.incrementAndGet();
        }
    }

    /** 잡은 잠금. 두 번 닫아도 한 번만 푼다. */
    private final class Lease implements Attempt {

        private final String key;
        private final String token;
        private final AtomicBoolean released = new AtomicBoolean();

        private Lease(String key, String token) {
            this.key = key;
            this.token = token;
        }

        @Override
        public Outcome outcome() {
            return Outcome.ACQUIRED;
        }

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) {
                release(key, token);
            }
        }
    }
}
