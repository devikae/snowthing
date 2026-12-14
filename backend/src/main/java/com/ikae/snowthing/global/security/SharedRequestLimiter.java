package com.ikae.snowthing.global.security;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.LongSupplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * 여러 서버가 함께 쓰는 속도 제한. 창을 어디에 둘지는 {@code snowthing.rate-limit.store}(mysql|redis, 기본 mysql)로
 * 고른다(IKA-133).
 *
 * <p>redis로 두면 Redis가 실패한 호출만 MySQL로 보낸다. 실패하면 {@link #REDIS_BACKOFF} 동안은 Redis를 부르지 않고 바로 MySQL을
 * 쓴다. 죽은 Redis 때문에 모든 요청이 명령 시간 초과(200ms)만큼 늦어지지 않게 하기 위해서다. 그 뒤 첫 요청이 다시 Redis를 시도한다. 경고 로그는
 * {@link #WARN_INTERVAL}에 한 번만 남기고, 그 사이 실패 수를 함께 적는다.
 */
@Slf4j
@Component
public class SharedRequestLimiter {
    /** sliding이면 허용될 때마다 만료를 현재 시각 + duration으로 미룬다. 마지막 시도부터 시간을 잰다. */
    public record Limit(String key, int count, Duration duration, boolean sliding) {
        public Limit(String key, int count, Duration duration) {
            this(key, count, duration, false);
        }
    }

    public record Decision(boolean available, long retryAfterSeconds, String deniedKey) {
        public Decision(boolean available, long retryAfterSeconds) {
            this(available, retryAfterSeconds, null);
        }

        public boolean allowed() {
            return available && retryAfterSeconds == 0;
        }
    }

    public enum Store {
        MYSQL,
        REDIS;

        static Store parse(String value) {
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new IllegalStateException(
                        "snowthing.rate-limit.store must be mysql or redis: " + value);
            }
        }
    }

    static final Duration REDIS_BACKOFF = Duration.ofSeconds(30);
    static final Duration WARN_INTERVAL = Duration.ofMinutes(1);

    private final RequestBudgetStore mysql;
    private final RequestBudgetStore redis;
    // 운영에서는 기동 때 한 번 정한다. final이 아닌 것은 통합 테스트가 공유 컨텍스트의 빈으로 두 저장소를 차례로 돌리기 위해서다.
    private volatile Store store;
    private final LongSupplier nanoTime;
    private volatile long redisSkipUntil;
    private volatile boolean redisDegraded;
    private final AtomicLong nextWarnAt;
    private final AtomicLong suppressedFailures = new AtomicLong();

    @Autowired
    public SharedRequestLimiter(
            MysqlRequestBudgetStore mysql,
            RedisRequestBudgetStore redis,
            @Value("${snowthing.rate-limit.store:mysql}") String store) {
        this(mysql, redis, Store.parse(store), System::nanoTime);
    }

    SharedRequestLimiter(
            RequestBudgetStore mysql,
            RequestBudgetStore redis,
            Store store,
            LongSupplier nanoTime) {
        this.mysql = mysql;
        this.redis = redis;
        this.store = store;
        this.nanoTime = nanoTime;
        long now = nanoTime.getAsLong();
        this.redisSkipUntil = now;
        this.nextWarnAt = new AtomicLong(now);
        log.info("rate limit store: {}", store.name().toLowerCase(Locale.ROOT));
    }

    public Store store() {
        return store;
    }

    public Decision acquire(List<Limit> requested) {
        var limits = new ArrayList<>(List.copyOf(requested));
        limits.sort(Comparator.comparing(Limit::key));
        return call("acquire", target -> target.acquire(limits));
    }

    /** 창을 지운다. 다음 요청은 0부터 센다. */
    public void reset(String key) {
        call(
                "reset",
                target -> {
                    target.reset(key);
                    return null;
                });
    }

    /** 이미 쓴 횟수 하나를 돌려준다. 창의 만료는 그대로 둔다. */
    public void refund(String key) {
        call(
                "refund",
                target -> {
                    target.refund(key);
                    return null;
                });
    }

    private <T> T call(String operation, Function<RequestBudgetStore, T> action) {
        if (store == Store.MYSQL || nanoTime.getAsLong() - redisSkipUntil < 0) {
            return action.apply(mysql);
        }
        try {
            T result = action.apply(redis);
            if (redisDegraded) {
                redisDegraded = false;
                log.info("rate limit store: redis recovered");
            }
            return result;
        } catch (RuntimeException exception) {
            onRedisFailure(operation, exception);
            return action.apply(mysql);
        }
    }

    private void onRedisFailure(String operation, RuntimeException exception) {
        long now = nanoTime.getAsLong();
        redisSkipUntil = now + REDIS_BACKOFF.toNanos();
        redisDegraded = true;
        long warnAt = nextWarnAt.get();
        if (now - warnAt >= 0 && nextWarnAt.compareAndSet(warnAt, now + WARN_INTERVAL.toNanos())) {
            // 키(이메일 해시, IP)와 비밀값은 남기지 않는다. 예외 종류와 메시지만 남긴다.
            log.warn(
                    "rate limit store: redis {} failed, using mysql for {}s (failures since last warning: {}): {}: {}",
                    operation,
                    REDIS_BACKOFF.toSeconds(),
                    suppressedFailures.getAndSet(0),
                    exception.getClass().getSimpleName(),
                    exception.getMessage());
        } else {
            suppressedFailures.incrementAndGet();
        }
    }
}
