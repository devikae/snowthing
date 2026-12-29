package com.ikae.snowthing.domain.resortweather.forecast;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.resortweather.config.ResortWeatherConfig;
import com.ikae.snowthing.domain.resortweather.source.ResortLocation;
import com.ikae.snowthing.domain.resortweather.source.ResortLocations;
import com.ikae.snowthing.domain.resortweather.source.WeatherFetchException;
import com.ikae.snowthing.global.cache.GlobalCache;
import com.ikae.snowthing.global.cache.TieredGlobalCache;
import com.ikae.snowthing.global.lock.DistributedLock;

import lombok.extern.slf4j.Slf4j;

/**
 * 리조트 전체 주간 예보를 한 덩어리로 캐시한다. 현재 기온({@code ResortWeatherService})과 같은 방식으로 요청이 있을 때만 받는다.
 *
 * <ul>
 *   <li>1시간 미만: 저장된 값을 그대로 응답
 *   <li>1~6시간: 저장된 값을 바로 응답하고 백그라운드에서 한 번 갱신
 *   <li>6시간 이상이거나 없음: 요청 스레드에서 받는다. 동시 요청은 한 번만 받는다
 *   <li>받기에 실패하면 5분 동안 다시 시도하지 않는다
 * </ul>
 *
 * 값은 전역 캐시({@link GlobalCache}, IKA-231)에 키 하나로 둔다. 캐시가 레디스면 서버가 여러 대여도 한 서버가 받은 예보를 다른 서버가 그대로 쓴다.
 * 동시 요청은 서버 안 잠금으로 한 번만 받고, 캐시가 레디스면 서버 간 잠금 {@code lock:weekly-weather:v1}로 서버 사이에서도 한 번만 받는다
 * (ADR-4604). 잠금을 기다린 뒤에는 그새 다른 서버가 받아 둔 값이 있는지 다시 본다.
 */
@Slf4j
@Service
public class WeeklyWeatherService {

    static final Duration FRESH_FOR = Duration.ofHours(1);
    static final Duration USABLE_FOR = Duration.ofHours(6);
    static final Duration FAILURE_BACKOFF = Duration.ofMinutes(5);
    static final int DAYS = 7;
    static final String CACHE_KEY = "weekly-weather:v1";

    /**
     * Open-Meteo 한 번(연결 1초 + 읽기 2초)과 리조트 조회를 합쳐도 3초 남짓이다. 기다리는 쪽 한도 7초보다 길게 10초로 둔다. 리조트 기온 잠금과 같은
     * 값이다(ADR-4604).
     */
    static final Duration LOCK_TTL = Duration.ofSeconds(10);

    /** 다른 서버가 받는 동안 요청이 기다리는 한도. 리조트 기온 요청 수집과 같다. */
    static final Duration WAIT_FOR_OTHER_SERVER = Duration.ofSeconds(7);

    /** 쓸 수 있는 기간에 실패 대기를 더한 만큼 둔다. 그보다 오래된 값은 어차피 쓰지 않는다. */
    static final Duration RETENTION = USABLE_FOR.plus(FAILURE_BACKOFF);

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final ResortRepository resortRepository;
    private final OpenMeteoForecastClient client;
    private final Executor executor;
    private final Clock clock;
    private final ReentrantLock loadLock = new ReentrantLock();
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private final GlobalCache cache;
    private final DistributedLock lock;

    @Autowired
    public WeeklyWeatherService(
            ResortRepository resortRepository,
            OpenMeteoForecastClient client,
            @Qualifier(ResortWeatherConfig.REFRESH_EXECUTOR) Executor executor,
            GlobalCache cache,
            DistributedLock lock) {
        this(resortRepository, client, executor, Clock.systemUTC(), cache, lock);
    }

    /** 테스트용. 서버 메모리 캐시를 쓴다. */
    WeeklyWeatherService(
            ResortRepository resortRepository,
            OpenMeteoForecastClient client,
            Executor executor,
            Clock clock) {
        this(resortRepository, client, executor, clock, TieredGlobalCache.localOnly());
    }

    WeeklyWeatherService(
            ResortRepository resortRepository,
            OpenMeteoForecastClient client,
            Executor executor,
            Clock clock,
            GlobalCache cache) {
        this(resortRepository, client, executor, clock, cache, DistributedLock.NONE);
    }

    WeeklyWeatherService(
            ResortRepository resortRepository,
            OpenMeteoForecastClient client,
            Executor executor,
            Clock clock,
            GlobalCache cache,
            DistributedLock lock) {
        this.resortRepository = resortRepository;
        this.client = client;
        this.executor = executor;
        this.clock = clock;
        this.cache = cache;
        this.lock = lock;
    }

    /** 저장된 값만 읽는다. 없거나 오래됐어도 외부를 부르지 않는다. */
    public Optional<WeeklyWeatherResponse> getStoredWeeklyWeather() {
        Instant now = clock.instant();
        Snapshot current = snapshot();
        return isUsable(current, now) ? Optional.of(response(current, now)) : Optional.empty();
    }

    /** 보여 줄 값이 없으면 빈 값. */
    public Optional<WeeklyWeatherResponse> getWeeklyWeather() {
        Instant now = clock.instant();
        Snapshot current = snapshot();
        if (isUsable(current, now)) {
            boolean aging = !now.isBefore(current.fetchedAt().plus(FRESH_FOR));
            if (aging && !recentlyFailed(current, now)) {
                refreshInBackground();
            }
            return Optional.of(response(current, now));
        }
        if (recentlyFailed(current, now)) {
            return Optional.empty();
        }
        loadLock.lock();
        try {
            // 기다리는 동안 앞선 요청이 받아 두었으면 서버 간 잠금도 잡지 않는다.
            current = snapshot();
            if (!isUsable(current, now) && !recentlyFailed(current, now)) {
                // 다른 서버가 받고 있으면 끝날 때까지 기다린다. 끝내 못 잡으면 지금 캐시에 있는 값으로 답한다.
                current =
                        lock.callExclusively(
                                CACHE_KEY,
                                LOCK_TTL,
                                WAIT_FOR_OTHER_SERVER,
                                () -> collectUnlessDone(false),
                                this::snapshot);
            }
        } finally {
            loadLock.unlock();
        }
        Instant after = clock.instant();
        return isUsable(current, after) ? Optional.of(response(current, after)) : Optional.empty();
    }

    private void refreshInBackground() {
        if (!refreshing.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(
                    () -> {
                        loadLock.lock();
                        try {
                            // 다른 서버가 받고 있으면 건너뛴다. 받은 값은 전역 캐시로 온다.
                            lock.callExclusively(
                                    CACHE_KEY,
                                    LOCK_TTL,
                                    Duration.ZERO,
                                    () -> collectUnlessDone(true),
                                    () -> null);
                        } finally {
                            loadLock.unlock();
                            refreshing.set(false);
                        }
                    });
        } catch (RejectedExecutionException exception) {
            refreshing.set(false);
            log.debug("주간 예보 미리 갱신을 건너뜁니다. 실행기가 가득 찼습니다.");
        }
    }

    /**
     * 두 잠금을 모두 잡은 스레드만 부른다. 기다리는 동안 앞선 요청(다른 서버 포함)이 받아 두었으면(미리 갱신은 1시간 미만의 값, 요청 수집은 쓸 수 있는 값) 다시
     * 받지 않는다. 그새 실패가 기록됐어도 5분 동안은 다시 받지 않는다.
     */
    private Snapshot collectUnlessDone(boolean background) {
        Snapshot current = snapshot();
        Instant now = clock.instant();
        boolean done = background ? isFresh(current, now) : isUsable(current, now);
        if (done || recentlyFailed(current, now)) {
            return current;
        }
        return collect();
    }

    private Snapshot collect() {
        Instant now = clock.instant();
        Snapshot next;
        try {
            // 리조트 조회도 안에 둔다. DB가 실패해도 실패 대기가 적용되고 요청마다 500이 나지 않는다.
            List<Resort> resorts = resortRepository.findServiceResorts();
            List<ResortLocation> locations =
                    resorts.stream()
                            .map(resort -> ResortLocations.find(resort.getCode()))
                            .flatMap(Optional::stream)
                            .toList();
            Map<String, LocationForecast> forecasts =
                    locations.isEmpty() ? Map.of() : client.fetch(locations);
            List<ResortForecast> resortForecasts =
                    resorts.stream()
                            .filter(resort -> forecasts.containsKey(resort.getCode()))
                            .map(resort -> forecast(resort, forecasts.get(resort.getCode())))
                            .toList();
            next = new Snapshot(resortForecasts, now, null);
        } catch (RuntimeException exception) {
            // 예상 밖 예외도 실패 대기를 적용해 외부 API를 요청마다 두드리지 않는다.
            log.warn(
                    "주간 예보 수집 실패 reason={}",
                    exception instanceof WeatherFetchException
                            ? exception.getMessage()
                            : exception.getClass().getSimpleName());
            Snapshot previous = snapshot();
            next =
                    previous == null
                            ? new Snapshot(null, null, now)
                            : new Snapshot(previous.resorts(), previous.fetchedAt(), now);
        }
        cache.put(CACHE_KEY, next, RETENTION);
        return next;
    }

    private Snapshot snapshot() {
        return cache.get(CACHE_KEY, Snapshot.class);
    }

    private static ResortForecast forecast(Resort resort, LocationForecast fetched) {
        ResortLocation location = ResortLocations.find(resort.getCode()).orElseThrow();
        return new ResortForecast(
                resort.getCode(),
                resort.getName(),
                location.base().elevation(),
                location.summit().elevation(),
                fetched.humidity(),
                fetched.days());
    }

    private static WeeklyWeatherResponse response(Snapshot current, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, KST);
        return new WeeklyWeatherResponse(
                current.fetchedAt().atZone(KST).toOffsetDateTime(),
                current.failedAt() != null,
                current.resorts().stream().map(resort -> resort.upcoming(today, DAYS)).toList());
    }

    private static boolean isUsable(Snapshot current, Instant now) {
        return current != null
                && current.resorts() != null
                && now.isBefore(current.fetchedAt().plus(USABLE_FOR));
    }

    private static boolean isFresh(Snapshot current, Instant now) {
        return isUsable(current, now) && now.isBefore(current.fetchedAt().plus(FRESH_FOR));
    }

    private static boolean recentlyFailed(Snapshot current, Instant now) {
        return current != null
                && current.failedAt() != null
                && now.isBefore(current.failedAt().plus(FAILURE_BACKOFF));
    }

    /**
     * @param resorts 마지막으로 성공한 값. 한 번도 성공하지 못했으면 null
     * @param failedAt 마지막 실패 시각. 성공하면 null
     */
    record Snapshot(List<ResortForecast> resorts, Instant fetchedAt, Instant failedAt) {}
}
