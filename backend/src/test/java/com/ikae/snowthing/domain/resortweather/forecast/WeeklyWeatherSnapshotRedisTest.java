package com.ikae.snowthing.domain.resortweather.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.ikae.snowthing.global.cache.RedisCacheStore;
import com.ikae.snowthing.global.cache.TieredGlobalCache;
import com.ikae.snowthing.support.StandaloneRedis;

/** 주간 날씨 스냅샷이 레디스 JSON으로 그대로 오가는지 본다 (IKA-231). 다른 서버가 읽어도 같은 값이어야 한다. */
class WeeklyWeatherSnapshotRedisTest {

    @Test
    void snapshotSurvivesJsonRoundTrip() {
        String key = "test-weekly-" + UUID.randomUUID();
        try (StandaloneRedis redis = StandaloneRedis.open()) {
            TieredGlobalCache store =
                    new TieredGlobalCache(new RedisCacheStore(redis.template()), "redis");
            WeeklyWeatherService.Snapshot snapshot =
                    new WeeklyWeatherService.Snapshot(
                            List.of(
                                    new ResortForecast(
                                            "HIGH1",
                                            "하이원",
                                            750,
                                            1340,
                                            null,
                                            List.of(
                                                    new DailyForecast(
                                                            LocalDate.of(2026, 12, 15),
                                                            71,
                                                            40,
                                                            new DailyForecast.Temperature(
                                                                    -8.5, -1.0),
                                                            new DailyForecast.Temperature(
                                                                    null, -6.2),
                                                            3.4,
                                                            LocalDateTime.of(2026, 12, 15, 7, 38),
                                                            LocalDateTime.of(
                                                                    2026, 12, 15, 17, 14))))),
                            Instant.parse("2026-12-15T00:00:00Z"),
                            null);
            try {
                store.put(key, snapshot, Duration.ofMinutes(1));
                assertThat(store.get(key, WeeklyWeatherService.Snapshot.class)).isEqualTo(snapshot);
            } finally {
                store.evict(key);
            }
        }
    }
}
