package com.ikae.snowthing.domain.resortweather.cache;

import java.util.function.Supplier;

/**
 * 같은 키의 수집이 동시에 여러 번 나가지 않게 조정한다. JVM 안에서 합치고, 캐시가 레디스면 {@code SET NX PX} 잠금으로 서버 간에도 한 대만 수집한다
 * (ADR-1901, ADR-4604).
 *
 * <p>loader는 잠금을 잡은 뒤에 불린다. 기다리는 동안 다른 서버가 받아 두었을 수 있으므로 loader가 저장소를 다시 확인한다.
 */
public interface WeatherRefreshCoordinator {

    /** 호출한 스레드가 결과를 기다린다. 이미 같은 키를 수집 중이면 그 결과를 같이 받는다. 끝내 받지 못하면 null. */
    WeatherSnapshot loadNow(String key, Supplier<WeatherSnapshot> loader);

    /** 기다리지 않는다. 이미 수집 중이거나(다른 서버 포함) 실행기가 가득 차면 아무것도 하지 않는다. */
    void refreshInBackground(String key, Supplier<WeatherSnapshot> loader);
}
