package com.ikae.snowthing.global.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.resortcam.dto.ResortCameraGroupResponse;
import com.ikae.snowthing.domain.resortcam.dto.ResortCameraItemResponse;
import com.ikae.snowthing.domain.resortcam.dto.ResortCameraListResponse;
import com.ikae.snowthing.domain.resortcam.entity.CameraSourceType;
import com.ikae.snowthing.domain.resortweather.cache.WeatherSnapshot;
import com.ikae.snowthing.domain.resortweather.source.WeatherReading;
import com.ikae.snowthing.domain.resortweather.source.WeatherSourceType;
import com.ikae.snowthing.global.cache.GlobalCache.Store;
import com.ikae.snowthing.support.StandaloneRedis;

/** 글로벌 캐시가 레디스에 JSON으로 오가는지, 레디스가 죽으면 서버 메모리로 넘어가는지 본다 (IKA-231). */
class TieredGlobalCacheTest {

    private final String prefix = "test-" + UUID.randomUUID() + ":";
    private StandaloneRedis redis;

    @AfterEach
    void close() {
        if (redis == null) {
            return;
        }
        try {
            redis.template()
                    .delete(redis.template().keys(RedisCacheStore.KEY_PREFIX + prefix + "*"));
        } catch (RuntimeException ignored) {
            // 장애 흉내 연결은 지울 것이 없다.
        } finally {
            redis.close();
        }
    }

    @Test
    void concurrentMissesOnOneServerCallTheOriginOnce() throws Exception {
        TieredGlobalCache cache = TieredGlobalCache.localOnly();
        java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        List<Thread> threads = new java.util.ArrayList<>();
        java.util.Set<String> seen = java.util.concurrent.ConcurrentHashMap.newKeySet();
        for (int i = 0; i < 32; i++) {
            threads.add(
                    Thread.ofVirtual()
                            .start(
                                    () -> {
                                        try {
                                            go.await();
                                        } catch (InterruptedException e) {
                                            return;
                                        }
                                        seen.add(
                                                cache.getOrLoad(
                                                        "same",
                                                        String.class,
                                                        Duration.ofMinutes(1),
                                                        () -> {
                                                            calls.incrementAndGet();
                                                            try {
                                                                Thread.sleep(100);
                                                            } catch (InterruptedException e) {
                                                                Thread.currentThread().interrupt();
                                                            }
                                                            return "loaded";
                                                        }));
                                    }));
        }
        go.countDown();
        for (Thread t : threads) {
            t.join();
        }

        assertThat(calls.get()).isEqualTo(1);
        assertThat(seen).containsExactly("loaded");
    }

    @Test
    void localModeKeepsValuesInMemoryUntilTtl() {
        AtomicLong nanos = new AtomicLong();
        FakeTicker ticker = new FakeTicker(nanos);
        TieredGlobalCache cache =
                new TieredGlobalCache(null, new LocalCacheStore(ticker), Store.LOCAL, nanos::get);

        cache.put("a", "value", Duration.ofSeconds(10));
        assertThat(cache.get("a", String.class)).isEqualTo("value");

        nanos.addAndGet(Duration.ofSeconds(11).toNanos());
        assertThat(cache.get("a", String.class)).isNull();
    }

    @Test
    void redisModeRoundTripsRecordsAsJson() {
        redis = StandaloneRedis.open();
        TieredGlobalCache cache = redisCache(redis);

        WeatherSnapshot snapshot =
                new WeatherSnapshot(
                        new WeatherReading(
                                new BigDecimal("-3.5"),
                                "맑음",
                                OffsetDateTime.of(2026, 12, 15, 9, 0, 0, 0, ZoneOffset.ofHours(9)),
                                WeatherSourceType.values()[0]),
                        Instant.parse("2026-12-15T00:00:00Z"),
                        null);
        ResortCameraListResponse cams =
                new ResortCameraListResponse(
                        List.of(
                                new ResortCameraGroupResponse(
                                        "HIGH1",
                                        "하이원",
                                        "강원",
                                        1,
                                        List.of(
                                                new ResortCameraItemResponse(
                                                        "cam-1",
                                                        "정상",
                                                        CameraSourceType.values()[0],
                                                        "https://example.com/a",
                                                        null,
                                                        1)))));

        cache.put(prefix + "weather", snapshot, Duration.ofMinutes(1));
        cache.put(prefix + "cams", cams, Duration.ofMinutes(1));

        // 다른 서버처럼 서버 메모리가 빈 캐시로 읽는다.
        TieredGlobalCache other = redisCache(redis);
        assertThat(other.get(prefix + "weather", WeatherSnapshot.class)).isEqualTo(snapshot);
        assertThat(other.get(prefix + "cams", ResortCameraListResponse.class)).isEqualTo(cams);
        assertThat(redis.template().getExpire(RedisCacheStore.KEY_PREFIX + prefix + "cams"))
                .isBetween(1L, 60L);

        other.evict(prefix + "cams");
        assertThat(cache.get(prefix + "cams", ResortCameraListResponse.class)).isNull();
    }

    @Test
    void unreadableJsonIsTreatedAsMiss() {
        redis = StandaloneRedis.open();
        TieredGlobalCache cache = redisCache(redis);
        redis.template()
                .opsForValue()
                .set(RedisCacheStore.KEY_PREFIX + prefix + "bad", "{not json");

        assertThat(cache.get(prefix + "bad", WeatherSnapshot.class)).isNull();
        assertThat(
                        cache.getOrLoad(
                                prefix + "bad", String.class, Duration.ofMinutes(1), () -> "fresh"))
                .isEqualTo("fresh");
        assertThat(cache.get(prefix + "bad", String.class)).isEqualTo("fresh");
    }

    @Test
    void redisDownFallsBackToLocalWithoutThrowing() {
        redis = StandaloneRedis.unreachable();
        AtomicLong nanos = new AtomicLong();
        TieredGlobalCache cache =
                new TieredGlobalCache(
                        new RedisCacheStore(redis.template()),
                        new LocalCacheStore(),
                        Store.REDIS,
                        nanos::get);

        assertThatCode(() -> cache.put("k", "v", Duration.ofMinutes(1))).doesNotThrowAnyException();
        assertThat(cache.get("k", String.class)).isEqualTo("v");
        assertThat(cache.getOrLoad("k2", String.class, Duration.ofMinutes(1), () -> "loaded"))
                .isEqualTo("loaded");
        assertThat(cache.get("k2", String.class)).isEqualTo("loaded");

        // 30초 뒤에도 레디스가 없으면 다시 서버 메모리로 답한다.
        nanos.addAndGet(Duration.ofSeconds(31).toNanos());
        assertThat(cache.get("k", String.class)).isEqualTo("v");
    }

    private static TieredGlobalCache redisCache(StandaloneRedis redis) {
        return new TieredGlobalCache(
                new RedisCacheStore(redis.template()),
                new LocalCacheStore(),
                Store.REDIS,
                System::nanoTime);
    }

    private record FakeTicker(AtomicLong nanos)
            implements com.github.benmanes.caffeine.cache.Ticker {
        @Override
        public long read() {
            return nanos.get();
        }
    }
}
