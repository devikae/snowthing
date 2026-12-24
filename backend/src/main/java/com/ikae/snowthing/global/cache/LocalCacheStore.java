package com.ikae.snowthing.global.cache;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;

/** 서버 메모리 캐시. 키마다 다른 만료를 두려고 {@link Expiry}로 항목에 적힌 TTL을 쓴다. */
final class LocalCacheStore {

    static final int MAX_ENTRIES = 10_000;

    private record Entry(Object value, long ttlNanos) {}

    private final Cache<String, Entry> cache;

    LocalCacheStore() {
        this(null);
    }

    /** 테스트가 시간을 돌릴 수 있게 Caffeine 시계를 받는다. null이면 시스템 시계. */
    LocalCacheStore(com.github.benmanes.caffeine.cache.Ticker ticker) {
        Caffeine<String, Entry> builder =
                Caffeine.newBuilder()
                        .maximumSize(MAX_ENTRIES)
                        .expireAfter(
                                new Expiry<String, Entry>() {
                                    @Override
                                    public long expireAfterCreate(
                                            String key, Entry entry, long currentTime) {
                                        return entry.ttlNanos();
                                    }

                                    @Override
                                    public long expireAfterUpdate(
                                            String key,
                                            Entry entry,
                                            long currentTime,
                                            long currentDuration) {
                                        return entry.ttlNanos();
                                    }

                                    @Override
                                    public long expireAfterRead(
                                            String key,
                                            Entry entry,
                                            long currentTime,
                                            long currentDuration) {
                                        return currentDuration;
                                    }
                                });
        if (ticker != null) {
            builder.ticker(ticker);
        }
        this.cache = builder.build();
    }

    <T> T get(String key, Class<T> type) {
        Entry entry = cache.getIfPresent(key);
        if (entry == null || !type.isInstance(entry.value())) {
            return null;
        }
        return type.cast(entry.value());
    }

    void put(String key, Object value, Duration ttl) {
        cache.put(key, new Entry(value, Math.max(1, ttl.toNanos())));
    }

    void evict(String key) {
        cache.invalidate(key);
    }

    void clear() {
        cache.invalidateAll();
    }
}
