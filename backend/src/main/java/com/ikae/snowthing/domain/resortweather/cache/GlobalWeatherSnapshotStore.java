package com.ikae.snowthing.domain.resortweather.cache;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.cache.GlobalCache;

/**
 * 리조트 기온 스냅샷을 전역 캐시에 둔다 (IKA-231, ADR-1901의 E안). 캐시가 레디스면 서버가 여러 대여도 한 서버가 받은 기온을 다른 서버가 그대로 쓴다. 보관
 * 기간은 서버 메모리 구현과 같은 30분이다. 키 규칙은 {@link WeatherSnapshotStore#key(String)} 그대로다.
 *
 * <p>같은 키를 동시에 수집하지 않게 하는 조정({@link LocalWeatherRefreshCoordinator})은 아직 서버 안에서만 한다. 서버가 늘면 서버마다
 * 8분에 한 번 수집할 수 있다. 서버 간 잠금(SET NX PX)은 그때 붙인다.
 */
@Component
public class GlobalWeatherSnapshotStore implements WeatherSnapshotStore {

    private final GlobalCache cache;

    public GlobalWeatherSnapshotStore(GlobalCache cache) {
        this.cache = cache;
    }

    @Override
    public WeatherSnapshot get(String key) {
        return cache.get(key, WeatherSnapshot.class);
    }

    @Override
    public void put(String key, WeatherSnapshot snapshot) {
        cache.put(key, snapshot, InMemoryWeatherSnapshotStore.RETENTION);
    }
}
