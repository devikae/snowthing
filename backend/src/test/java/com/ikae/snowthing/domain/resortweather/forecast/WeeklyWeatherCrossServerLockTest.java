package com.ikae.snowthing.domain.resortweather.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.global.cache.GlobalCache;
import com.ikae.snowthing.global.cache.RedisCacheStore;
import com.ikae.snowthing.global.cache.TieredGlobalCache;
import com.ikae.snowthing.global.lock.DistributedLock;
import com.ikae.snowthing.global.lock.RedisDistributedLock;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * 서버 두 대가 레디스 하나를 같이 쓸 때 주간 예보를 한 번만 받는지 본다 (IKA-231, ADR-4604).
 *
 * <p>캐시 키와 잠금 이름이 고정({@code weekly-weather:v1})이라 같은 레디스를 쓰는 다른 테스트, 측정과 겹치지 않게 앞에 무작위 접두사를 붙인다.
 */
class WeeklyWeatherCrossServerLockTest {

    private static final int REQUESTS = 64;
    private static final long ORIGIN_MS = 300;

    private final String prefix = "test-" + UUID.randomUUID() + ":";
    private final AtomicInteger originCalls = new AtomicInteger();
    private StandaloneRedis redis;
    private ResortRepository resorts;
    private OpenMeteoForecastClient client;

    @BeforeEach
    void setUp() {
        redis = StandaloneRedis.open();
        resorts = mock(ResortRepository.class);
        Resort high1 = mock(Resort.class);
        when(high1.getCode()).thenReturn("HIGH1");
        when(high1.getName()).thenReturn("하이원");
        when(resorts.findServiceResorts()).thenReturn(List.of(high1));
        client = mock(OpenMeteoForecastClient.class);
        when(client.fetch(anyList()))
                .thenAnswer(
                        invocation -> {
                            originCalls.incrementAndGet();
                            Thread.sleep(ORIGIN_MS);
                            return Map.of("HIGH1", new LocationForecast(72, days()));
                        });
    }

    @AfterEach
    void tearDown() {
        try {
            redis.template().delete("cache:" + prefix + WeeklyWeatherService.CACHE_KEY);
            redis.template().delete("lock:" + prefix + WeeklyWeatherService.CACHE_KEY);
        } finally {
            redis.close();
        }
    }

    @Test
    void coldCacheOnTwoServersCallsOpenMeteoOnce() throws Exception {
        WeeklyWeatherService a = server(redis);
        WeeklyWeatherService b = server(redis);

        List<Optional<WeeklyWeatherResponse>> responses = requestConcurrently(a, b);

        assertThat(originCalls).hasValue(1);
        assertThat(responses).allSatisfy(response -> assertThat(response).isPresent());
        assertThat(redis.template().hasKey("lock:" + prefix + WeeklyWeatherService.CACHE_KEY))
                .isFalse();
    }

    @Test
    void redisDownMakesEachServerFetchOnItsOwnWithoutErrors() throws Exception {
        try (StandaloneRedis down = StandaloneRedis.unreachable()) {
            WeeklyWeatherService a = server(down);
            WeeklyWeatherService b = server(down);

            List<Optional<WeeklyWeatherResponse>> responses = requestConcurrently(a, b);

            assertThat(originCalls).hasValue(2);
            assertThat(responses).allSatisfy(response -> assertThat(response).isPresent());
        }
    }

    private List<Optional<WeeklyWeatherResponse>> requestConcurrently(
            WeeklyWeatherService a, WeeklyWeatherService b) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Optional<WeeklyWeatherResponse>>> futures = new ArrayList<>();
        try (ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < REQUESTS; i++) {
                WeeklyWeatherService server = (i & 1) == 0 ? a : b;
                futures.add(
                        requests.submit(
                                () -> {
                                    go.await();
                                    return server.getWeeklyWeather();
                                }));
            }
            go.countDown();
        }
        List<Optional<WeeklyWeatherResponse>> responses = new ArrayList<>();
        for (Future<Optional<WeeklyWeatherResponse>> future : futures) {
            responses.add(future.get());
        }
        return responses;
    }

    /** 서버 한 대. 캐시와 잠금은 레디스, 서버 안 잠금은 서버마다 따로다. */
    private WeeklyWeatherService server(StandaloneRedis connection) {
        GlobalCache cache =
                new PrefixedCache(
                        new TieredGlobalCache(new RedisCacheStore(connection.template()), "redis"),
                        prefix);
        RedisDistributedLock redisLock = new RedisDistributedLock(connection.template());
        DistributedLock lock = (name, ttl) -> redisLock.tryAcquire(prefix + name, ttl);
        return new WeeklyWeatherService(
                resorts, client, Runnable::run, Clock.systemUTC(), cache, lock);
    }

    private static List<DailyForecast> days() {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        return IntStream.range(0, OpenMeteoForecastClient.FORECAST_DAYS)
                .mapToObj(
                        offset ->
                                new DailyForecast(
                                        today.plusDays(offset),
                                        71,
                                        80,
                                        new DailyForecast.Temperature(-3.0, 1.0),
                                        new DailyForecast.Temperature(-8.0, -4.0),
                                        2.5,
                                        null,
                                        null))
                .toList();
    }

    /** 키 앞에 접두사를 붙이는 캐시. 고정 키를 쓰는 서비스를 다른 테스트와 떼어 놓는다. */
    private record PrefixedCache(GlobalCache delegate, String prefix) implements GlobalCache {

        @Override
        public <T> T get(String key, Class<T> type) {
            return delegate.get(prefix + key, type);
        }

        @Override
        public void put(String key, Object value, Duration ttl) {
            delegate.put(prefix + key, value, ttl);
        }

        @Override
        public void evict(String key) {
            delegate.evict(prefix + key);
        }
    }
}
