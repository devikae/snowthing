package com.ikae.snowthing.domain.resortweather.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.resortweather.cache.GlobalWeatherSnapshotStore;
import com.ikae.snowthing.domain.resortweather.cache.LocalWeatherRefreshCoordinator;
import com.ikae.snowthing.domain.resortweather.cache.WeatherSnapshot;
import com.ikae.snowthing.domain.resortweather.cache.WeatherSnapshotStore;
import com.ikae.snowthing.domain.resortweather.dto.ResortWeatherResponse;
import com.ikae.snowthing.domain.resortweather.source.ResortWeatherSource;
import com.ikae.snowthing.domain.resortweather.source.ResortWeatherSourceRegistry;
import com.ikae.snowthing.domain.resortweather.source.WeatherReading;
import com.ikae.snowthing.domain.resortweather.source.WeatherSourceType;
import com.ikae.snowthing.global.cache.RedisCacheStore;
import com.ikae.snowthing.global.cache.TieredGlobalCache;
import com.ikae.snowthing.global.lock.DistributedLock;
import com.ikae.snowthing.global.lock.DistributedLock.Attempt;
import com.ikae.snowthing.global.lock.DistributedLock.Outcome;
import com.ikae.snowthing.global.lock.RedisDistributedLock;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * 서버 두 대가 레디스 하나(캐시와 잠금)를 같이 쓸 때 리조트 기온을 한 번만 받는지 본다 (IKA-231, ADR-4604).
 *
 * <p>서버 한 대는 서비스, 서버 안 조정, 레디스 잠금 객체를 따로 가진다. 저장소(레디스)만 같다. 리조트 코드는 테스트마다 무작위라 다른 테스트와 키가 겹치지 않는다.
 */
class ResortWeatherCrossServerLockTest {

    private static final int REQUESTS = 64;
    private static final long ORIGIN_MS = 300;

    private final String resortCode = "LOCKTEST_" + UUID.randomUUID();
    private final String key = WeatherSnapshotStore.key(resortCode);
    private final SlowSource origin = new SlowSource();
    private StandaloneRedis redis;
    private ExecutorService refreshPool;

    @BeforeEach
    void setUp() {
        redis = StandaloneRedis.open();
        refreshPool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        refreshPool.shutdownNow();
        try {
            redis.template().delete("cache:" + key);
            redis.template().delete("lock:" + key);
        } finally {
            redis.close();
        }
    }

    @Test
    void coldKeyOnTwoServersCallsTheOriginOnce() throws Exception {
        ResortWeatherService a = server(redis);
        ResortWeatherService b = server(redis);

        List<Optional<ResortWeatherResponse>> responses = requestConcurrently(a, b);

        assertThat(origin.calls).hasValue(1);
        assertThat(responses)
                .allSatisfy(
                        response ->
                                assertThat(response)
                                        .get()
                                        .extracting(ResortWeatherResponse::temperature)
                                        .isEqualTo(new BigDecimal("-3.5")));
        assertThat(redis.template().hasKey("lock:" + key)).isFalse();
    }

    @Test
    void serverWaitingOnTheLockUsesTheHoldersResultWithoutFetching() throws Exception {
        RedisDistributedLock other = new RedisDistributedLock(redis.template());
        WeatherSnapshotStore shared = store(redis);
        Attempt held = other.tryAcquire(key, Duration.ofSeconds(10));
        assertThat(held.outcome()).isEqualTo(Outcome.ACQUIRED);
        Thread.ofVirtual()
                .start(
                        () -> {
                            sleep(ORIGIN_MS);
                            shared.put(key, WeatherSnapshot.success(reading("1.5"), Instant.now()));
                            held.close();
                        });

        Optional<ResortWeatherResponse> response = server(redis).getWeather(resortCode);

        assertThat(response)
                .get()
                .extracting(ResortWeatherResponse::temperature)
                .isEqualTo(new BigDecimal("1.5"));
        assertThat(origin.calls).hasValue(0);
    }

    @Test
    void backgroundRefreshSkipsWhileAnotherServerHoldsTheLock() throws Exception {
        WeatherSnapshotStore shared = store(redis);
        shared.put(
                key,
                WeatherSnapshot.success(
                        reading("0.5"), Instant.now().minus(Duration.ofMinutes(9))));
        RedisDistributedLock other = new RedisDistributedLock(redis.template());
        ResortWeatherService a = server(redis, Runnable::run);

        try (Attempt held = other.tryAcquire(key, Duration.ofSeconds(10))) {
            assertThat(held.outcome()).isEqualTo(Outcome.ACQUIRED);
            assertThat(a.getWeather(resortCode)).isPresent();
            assertThat(origin.calls).hasValue(0);
        }

        assertThat(a.getWeather(resortCode)).isPresent();
        assertThat(origin.calls).hasValue(1);
    }

    @Test
    void redisDownMakesEachServerFetchOnItsOwnWithoutErrors() throws Exception {
        try (StandaloneRedis down = StandaloneRedis.unreachable()) {
            ResortWeatherService a = server(down);
            ResortWeatherService b = server(down);

            List<Optional<ResortWeatherResponse>> responses = requestConcurrently(a, b);

            // 잠금도 캐시도 서버마다 따로가 된다. 서버마다 한 번, 모두 두 번 받는다.
            assertThat(origin.calls).hasValue(2);
            assertThat(responses).allSatisfy(response -> assertThat(response).isPresent());
        }
    }

    private List<Optional<ResortWeatherResponse>> requestConcurrently(
            ResortWeatherService a, ResortWeatherService b) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Optional<ResortWeatherResponse>>> futures = new ArrayList<>();
        try (ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < REQUESTS; i++) {
                ResortWeatherService server = (i & 1) == 0 ? a : b;
                futures.add(
                        requests.submit(
                                () -> {
                                    go.await();
                                    return server.getWeather(resortCode);
                                }));
            }
            go.countDown();
        }
        List<Optional<ResortWeatherResponse>> responses = new ArrayList<>();
        for (Future<Optional<ResortWeatherResponse>> future : futures) {
            responses.add(future.get());
        }
        return responses;
    }

    private ResortWeatherService server(StandaloneRedis connection) {
        return server(connection, refreshPool);
    }

    /** 서버 한 대. 저장소와 잠금은 레디스, 서버 안 조정과 실패 대기 상태는 서버마다 따로다. */
    private ResortWeatherService server(
            StandaloneRedis connection, java.util.concurrent.Executor executor) {
        ResortRepository resorts = mock(ResortRepository.class);
        Resort resort = mock(Resort.class);
        when(resort.getCode()).thenReturn(resortCode);
        when(resorts.findServiceResorts()).thenReturn(List.of(resort));
        ResortWeatherSourceRegistry registry = mock(ResortWeatherSourceRegistry.class);
        when(registry.sourcesFor(anyString())).thenReturn(List.of(origin));
        DistributedLock lock = new RedisDistributedLock(connection.template());
        return new ResortWeatherService(
                resorts,
                registry,
                store(connection),
                new LocalWeatherRefreshCoordinator(executor, lock));
    }

    private static WeatherSnapshotStore store(StandaloneRedis connection) {
        return new GlobalWeatherSnapshotStore(
                new TieredGlobalCache(new RedisCacheStore(connection.template()), "redis"));
    }

    private static WeatherReading reading(String temperature) {
        return new WeatherReading(
                new BigDecimal(temperature),
                null,
                Instant.now().atOffset(ZoneOffset.ofHours(9)),
                WeatherSourceType.OFFICIAL);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /** 한 번에 300ms 걸리는 가짜 외부 API. 부른 횟수를 센다. */
    private static final class SlowSource implements ResortWeatherSource {

        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public WeatherSourceType type() {
            return WeatherSourceType.OFFICIAL;
        }

        @Override
        public WeatherReading fetch(Instant now) {
            calls.incrementAndGet();
            sleep(ORIGIN_MS);
            return reading("-3.5");
        }
    }
}
