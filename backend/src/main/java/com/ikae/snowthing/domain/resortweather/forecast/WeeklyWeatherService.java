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
 * 값이 하나뿐이고 서버도 한 대라 저장소 인터페이스 없이 필드에 둔다. 서버가 늘면 기온 캐시처럼 Redis 저장소로 뺀다.
 */
@Slf4j
@Service
public class WeeklyWeatherService {

    static final Duration FRESH_FOR = Duration.ofHours(1);
    static final Duration USABLE_FOR = Duration.ofHours(6);
    static final Duration FAILURE_BACKOFF = Duration.ofMinutes(5);
    static final int DAYS = 7;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final ResortRepository resortRepository;
    private final OpenMeteoForecastClient client;
    private final Executor executor;
    private final Clock clock;
    private final ReentrantLock loadLock = new ReentrantLock();
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private volatile Snapshot snapshot;

    @Autowired
    public WeeklyWeatherService(
            ResortRepository resortRepository,
            OpenMeteoForecastClient client,
            @Qualifier(ResortWeatherConfig.REFRESH_EXECUTOR) Executor executor) {
        this(resortRepository, client, executor, Clock.systemUTC());
    }

    WeeklyWeatherService(
            ResortRepository resortRepository,
            OpenMeteoForecastClient client,
            Executor executor,
            Clock clock) {
        this.resortRepository = resortRepository;
        this.client = client;
        this.executor = executor;
        this.clock = clock;
    }

    /** 보여 줄 값이 없으면 빈 값. */
    public Optional<WeeklyWeatherResponse> getWeeklyWeather() {
        Instant now = clock.instant();
        Snapshot current = snapshot;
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
            // 기다리는 동안 앞선 요청이 받아 두었으면 다시 받지 않는다.
            current = snapshot;
            if (!isUsable(current, now) && !recentlyFailed(current, now)) {
                current = collect();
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
                            collect();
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

    /** 잠금을 잡은 스레드만 부른다. */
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
            Snapshot previous = snapshot;
            next =
                    previous == null
                            ? new Snapshot(null, null, now)
                            : new Snapshot(previous.resorts(), previous.fetchedAt(), now);
        }
        snapshot = next;
        return next;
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

    private static boolean recentlyFailed(Snapshot current, Instant now) {
        return current != null
                && current.failedAt() != null
                && now.isBefore(current.failedAt().plus(FAILURE_BACKOFF));
    }

    /**
     * @param resorts 마지막으로 성공한 값. 한 번도 성공하지 못했으면 null
     * @param failedAt 마지막 실패 시각. 성공하면 null
     */
    private record Snapshot(List<ResortForecast> resorts, Instant fetchedAt, Instant failedAt) {}
}
