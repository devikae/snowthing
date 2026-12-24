package com.ikae.snowthing.global.cache;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * {@link GlobalCache} 구현 (IKA-231). 속도 제한 저장소(IKA-133, {@code SharedRequestLimiter})와 같은 방식으로 레디스
 * 장애를 다룬다.
 *
 * <ul>
 *   <li>store=local: 레디스를 부르지 않는다. 지금까지의 서버 메모리 캐시와 같다.
 *   <li>store=redis: 레디스가 실패하면 그 호출은 서버 메모리 캐시를 쓰고, {@link #REDIS_BACKOFF} 동안은 레디스를 부르지 않는다. 죽은 레디스
 *       때문에 모든 요청이 명령 시간 초과(200ms)만큼 늦어지지 않게 하기 위해서다. 그 뒤 첫 호출이 다시 레디스를 시도한다.
 *   <li>레디스가 돌아오면 장애 동안 서버 메모리에 쌓인 값을 비운다. 그 사이 다른 서버가 레디스 값을 바꿨을 수 있어서다.
 *   <li>경고 로그는 {@link #WARN_INTERVAL}에 한 번만 남기고, 그 사이 실패 수를 함께 적는다. 키와 값은 남기지 않는다.
 * </ul>
 *
 * <p>값을 JSON으로 읽지 못하면(배포 중 타입이 바뀐 경우 등) 레디스 장애로 보지 않고 없는 값으로 본다. 원본에서 다시 만들어 덮어쓴다.
 */
@Slf4j
@Component
public class TieredGlobalCache implements GlobalCache {

    static final Duration REDIS_BACKOFF = Duration.ofSeconds(30);
    static final Duration WARN_INTERVAL = Duration.ofMinutes(1);

    private final RedisCacheStore redis;
    private final LocalCacheStore local;
    private final Store store;
    private final LongSupplier nanoTime;
    private volatile long redisSkipUntil;
    private volatile boolean redisDegraded;
    private final AtomicLong nextWarnAt;
    private final AtomicLong suppressedFailures = new AtomicLong();

    /** 키마다 지금 원본을 부르고 있는 작업. 같은 서버 안의 동시 요청은 이 작업 하나를 기다린다. */
    private final ConcurrentHashMap<String, CompletableFuture<Object>> loading =
            new ConcurrentHashMap<>();

    @Autowired
    public TieredGlobalCache(
            RedisCacheStore redis, @Value("${snowthing.cache.store:local}") String store) {
        this(redis, new LocalCacheStore(), Store.parse(store), System::nanoTime);
    }

    TieredGlobalCache(
            RedisCacheStore redis, LocalCacheStore local, Store store, LongSupplier nanoTime) {
        this.redis = redis;
        this.local = local;
        this.store = store;
        this.nanoTime = nanoTime;
        long now = nanoTime.getAsLong();
        this.redisSkipUntil = now;
        this.nextWarnAt = new AtomicLong(now);
        log.info("global cache store: {}", store.name().toLowerCase(Locale.ROOT));
    }

    /** 레디스 없이 서버 메모리만 쓰는 캐시. 단위 테스트와 스프링 밖에서 만드는 객체가 쓴다. */
    public static TieredGlobalCache localOnly() {
        return new TieredGlobalCache(null, new LocalCacheStore(), Store.LOCAL, System::nanoTime);
    }

    public Store store() {
        return store;
    }

    /**
     * 빈 키를 여러 요청이 동시에 읽으면 원본을 한 번만 부른다(서버 안에서만). 캐시가 막 비었을 때 외부 API를 동시에 수십 번 부르지 않게 한다. 서버끼리는 묶지
     * 않으므로 서버 수만큼 부를 수 있다(ADR-4603).
     */
    @Override
    public <T> T getOrLoad(String key, Class<T> type, Duration ttl, Supplier<T> loader) {
        T cached = get(key, type);
        if (cached != null) {
            return cached;
        }
        CompletableFuture<Object> mine = new CompletableFuture<>();
        CompletableFuture<Object> running = loading.putIfAbsent(key, mine);
        if (running != null) {
            try {
                return type.cast(running.join());
            } catch (CompletionException failed) {
                // 먼저 부른 쪽이 실패했으면 이 요청이 직접 부른다.
                return loadAndPut(key, ttl, loader);
            }
        }
        try {
            T loaded = loadAndPut(key, ttl, loader);
            mine.complete(loaded);
            return loaded;
        } catch (RuntimeException exception) {
            mine.completeExceptionally(exception);
            throw exception;
        } finally {
            loading.remove(key, mine);
        }
    }

    private <T> T loadAndPut(String key, Duration ttl, Supplier<T> loader) {
        T loaded = loader.get();
        if (loaded != null) {
            put(key, loaded, ttl);
        }
        return loaded;
    }

    @Override
    public <T> T get(String key, Class<T> type) {
        if (!useRedis()) {
            return local.get(key, type);
        }
        try {
            T value = redis.get(key, type);
            onRedisSuccess();
            return value;
        } catch (tools.jackson.core.JacksonException unreadable) {
            log.debug("global cache: unreadable value, reloading. type={}", type.getSimpleName());
            return null;
        } catch (RuntimeException exception) {
            onRedisFailure("get", exception);
            return local.get(key, type);
        }
    }

    @Override
    public void put(String key, Object value, Duration ttl) {
        if (!useRedis()) {
            local.put(key, value, ttl);
            return;
        }
        try {
            redis.put(key, value, ttl);
            onRedisSuccess();
        } catch (RuntimeException exception) {
            onRedisFailure("put", exception);
            local.put(key, value, ttl);
        }
    }

    @Override
    public void evict(String key) {
        local.evict(key);
        if (store == Store.LOCAL) {
            return;
        }
        // 지우기는 장애 대기 중에도 레디스를 시도한다. 레디스에 낡은 값이 남으면 돌아온 뒤 그 값을 계속 읽기 때문이다.
        try {
            redis.evict(key);
            onRedisSuccess();
        } catch (RuntimeException exception) {
            onRedisFailure("evict", exception);
        }
    }

    private boolean useRedis() {
        return store == Store.REDIS && nanoTime.getAsLong() - redisSkipUntil >= 0;
    }

    private void onRedisSuccess() {
        if (redisDegraded) {
            redisDegraded = false;
            local.clear();
            log.info("global cache store: redis recovered");
        }
    }

    private void onRedisFailure(String operation, RuntimeException exception) {
        long now = nanoTime.getAsLong();
        redisSkipUntil = now + REDIS_BACKOFF.toNanos();
        redisDegraded = true;
        long warnAt = nextWarnAt.get();
        if (now - warnAt >= 0 && nextWarnAt.compareAndSet(warnAt, now + WARN_INTERVAL.toNanos())) {
            log.warn(
                    "global cache store: redis {} failed, using local memory for {}s (failures since last warning: {}): {}: {}",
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
