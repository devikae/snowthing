package com.ikae.snowthing.domain.resortweather.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.resortweather.cache.WeatherRefreshCoordinator;
import com.ikae.snowthing.domain.resortweather.cache.WeatherSnapshot;
import com.ikae.snowthing.domain.resortweather.cache.WeatherSnapshotStore;
import com.ikae.snowthing.domain.resortweather.dto.ResortWeatherResponse;
import com.ikae.snowthing.domain.resortweather.source.ResortWeatherSource;
import com.ikae.snowthing.domain.resortweather.source.ResortWeatherSourceRegistry;
import com.ikae.snowthing.domain.resortweather.source.WeatherFetchException;
import com.ikae.snowthing.domain.resortweather.source.WeatherReading;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.extern.slf4j.Slf4j;

/**
 * 요청이 있을 때만 수집하고, 값의 나이로 응답 방식을 정한다(stale-while-revalidate).
 *
 * <ul>
 *   <li>8분 미만: 저장된 값을 그대로 응답
 *   <li>8~30분: 저장된 값을 바로 응답하고 백그라운드에서 한 번 갱신
 *   <li>30분 이상이거나 없음: 요청 스레드에서 수집. 같은 리조트 동시 요청은 한 번만 수집
 *   <li>수집이 모두 실패하면 5분 동안 다시 시도하지 않는다
 * </ul>
 *
 * 캐시가 레디스면 서버 간 잠금으로 한 서버만 수집한다(IKA-231, ADR-4604). 잠금을 기다린 뒤에는 그새 다른 서버가 받아 둔 값이 있는지 다시 보고, 있으면 다시
 * 받지 않는다.
 */
@Slf4j
@Service
public class ResortWeatherService {

    static final Duration FRESH_FOR = Duration.ofMinutes(8);
    static final Duration USABLE_FOR = Duration.ofMinutes(30);
    static final Duration FAILURE_BACKOFF = Duration.ofMinutes(5);
    private static final Duration ACTIVE_CODES_CACHE = Duration.ofMinutes(5);
    private static final String ACTIVE_CODES_KEY = "active";

    private final ResortRepository resortRepository;
    private final ResortWeatherSourceRegistry registry;
    private final WeatherSnapshotStore store;
    private final WeatherRefreshCoordinator coordinator;
    private final Clock clock;
    private final Cache<String, Set<String>> activeResortCodes =
            Caffeine.newBuilder().expireAfterWrite(ACTIVE_CODES_CACHE).maximumSize(1).build();

    @Autowired
    public ResortWeatherService(
            ResortRepository resortRepository,
            ResortWeatherSourceRegistry registry,
            WeatherSnapshotStore store,
            WeatherRefreshCoordinator coordinator) {
        this(resortRepository, registry, store, coordinator, Clock.systemUTC());
    }

    ResortWeatherService(
            ResortRepository resortRepository,
            ResortWeatherSourceRegistry registry,
            WeatherSnapshotStore store,
            WeatherRefreshCoordinator coordinator,
            Clock clock) {
        this.resortRepository = resortRepository;
        this.registry = registry;
        this.store = store;
        this.coordinator = coordinator;
        this.clock = clock;
    }

    /** 활성 리조트가 아니면 RESORT_NOT_FOUND. 보여 줄 값이 없으면 빈 값. */
    public Optional<ResortWeatherResponse> getWeather(String resortCode) {
        requireActiveResort(resortCode);
        List<ResortWeatherSource> sources = registry.sourcesFor(resortCode);
        if (sources.isEmpty()) {
            return Optional.empty();
        }
        String key = WeatherSnapshotStore.key(resortCode);
        Instant now = clock.instant();
        WeatherSnapshot snapshot = store.get(key);

        if (isUsable(snapshot, now)) {
            boolean aging = !now.isBefore(snapshot.fetchedAt().plus(FRESH_FOR));
            if (aging && !recentlyFailed(snapshot, now)) {
                coordinator.refreshInBackground(
                        key, () -> collectUnlessDone(resortCode, sources, key, true));
            }
            return Optional.of(ResortWeatherResponse.of(resortCode, snapshot));
        }
        if (recentlyFailed(snapshot, now)) {
            return Optional.empty();
        }
        WeatherSnapshot loaded =
                coordinator.loadNow(key, () -> collectUnlessDone(resortCode, sources, key, false));
        if (!isUsable(loaded, clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(ResortWeatherResponse.of(resortCode, loaded));
    }

    /** 저장된 값만 읽는다. 없거나 오래됐어도 외부를 부르지 않아 요청 스레드에서 기다리는 일이 없다. */
    public Optional<ResortWeatherResponse> getStoredWeather(String resortCode) {
        requireActiveResort(resortCode);
        WeatherSnapshot snapshot = store.get(WeatherSnapshotStore.key(resortCode));
        return isUsable(snapshot, clock.instant())
                ? Optional.of(ResortWeatherResponse.of(resortCode, snapshot))
                : Optional.empty();
    }

    /**
     * 잠금을 잡은 뒤 부른다. 기다리는 동안 다른 서버가 받아 두었으면(미리 갱신은 8분 미만의 값, 요청 수집은 쓸 수 있는 값) 그 값을 돌려주고 외부를 부르지 않는다.
     * 그새 실패가 기록됐어도 5분 동안은 다시 부르지 않는다.
     */
    private WeatherSnapshot collectUnlessDone(
            String resortCode, List<ResortWeatherSource> sources, String key, boolean background) {
        WeatherSnapshot latest = store.get(key);
        Instant now = clock.instant();
        boolean done = background ? isFresh(latest, now) : isUsable(latest, now);
        if (done || recentlyFailed(latest, now)) {
            return latest;
        }
        return collect(resortCode, sources, key);
    }

    private WeatherSnapshot collect(
            String resortCode, List<ResortWeatherSource> sources, String key) {
        Instant now = clock.instant();
        for (ResortWeatherSource source : sources) {
            try {
                WeatherReading reading = source.fetch(now);
                WeatherSnapshot snapshot = WeatherSnapshot.success(reading, now);
                store.put(key, snapshot);
                return snapshot;
            } catch (RuntimeException exception) {
                // 파서의 DateTimeException 같은 예상 밖 예외도 다음 소스로 넘겨 대체와 실패 대기가 적용되게 한다.
                // 예상 밖 예외는 메시지 대신 종류만 남긴다. 같은 리조트는 실패 후 5분 동안 다시 수집하지 않아 로그도 그 이상
                // 자주 찍히지 않는다.
                log.warn(
                        "리조트 기온 수집 실패 resort={} source={} reason={}",
                        resortCode,
                        source.type(),
                        exception instanceof WeatherFetchException
                                ? exception.getMessage()
                                : exception.getClass().getSimpleName());
            }
        }
        WeatherSnapshot failed = WeatherSnapshot.failure(store.get(key), now);
        store.put(key, failed);
        return failed;
    }

    /** 활성 리조트 코드 전체(십여 건)를 한 번에 캐시한다. 공개 API라 없는 코드마다 DB를 조회하지 않게 한다. */
    private void requireActiveResort(String resortCode) {
        Set<String> codes =
                activeResortCodes.get(
                        ACTIVE_CODES_KEY,
                        key ->
                                resortRepository.findServiceResorts().stream()
                                        .map(Resort::getCode)
                                        .collect(Collectors.toUnmodifiableSet()));
        if (!codes.contains(resortCode)) {
            throw new CustomException(ErrorCode.RESORT_NOT_FOUND);
        }
    }

    private static boolean isUsable(WeatherSnapshot snapshot, Instant now) {
        return snapshot != null
                && snapshot.reading() != null
                && now.isBefore(snapshot.fetchedAt().plus(USABLE_FOR));
    }

    private static boolean isFresh(WeatherSnapshot snapshot, Instant now) {
        return isUsable(snapshot, now) && now.isBefore(snapshot.fetchedAt().plus(FRESH_FOR));
    }

    private static boolean recentlyFailed(WeatherSnapshot snapshot, Instant now) {
        return snapshot != null
                && snapshot.failedAt() != null
                && now.isBefore(snapshot.failedAt().plus(FAILURE_BACKOFF));
    }
}
