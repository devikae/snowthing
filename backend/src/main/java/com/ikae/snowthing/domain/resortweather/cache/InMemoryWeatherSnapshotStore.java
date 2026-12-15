package com.ikae.snowthing.domain.resortweather.cache;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/** 서버 메모리 저장소. 운영 빈은 {@link GlobalWeatherSnapshotStore}이고, 이 구현은 단위 테스트에서 쓴다(IKA-231). */
public class InMemoryWeatherSnapshotStore implements WeatherSnapshotStore {

    static final Duration RETENTION = Duration.ofMinutes(30);

    private final Cache<String, WeatherSnapshot> cache =
            Caffeine.newBuilder().expireAfterWrite(RETENTION).maximumSize(64).build();

    @Override
    public WeatherSnapshot get(String key) {
        return cache.getIfPresent(key);
    }

    @Override
    public void put(String key, WeatherSnapshot snapshot) {
        cache.put(key, snapshot);
    }
}
