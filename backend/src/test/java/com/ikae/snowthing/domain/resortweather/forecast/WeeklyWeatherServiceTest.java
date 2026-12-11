package com.ikae.snowthing.domain.resortweather.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.resortweather.source.WeatherFetchException;

/** 백그라운드 갱신은 호출 스레드에서 바로 실행되게 해 시간 경계를 결정적으로 검증한다. */
class WeeklyWeatherServiceTest {

    /** 2026-12-11 09:00 KST. */
    private static final Instant START = Instant.parse("2026-12-11T00:00:00Z");

    private final MutableClock clock = new MutableClock(START);
    private ResortRepository resortRepository;
    private OpenMeteoForecastClient client;
    private WeeklyWeatherService service;

    @BeforeEach
    void setUp() {
        resortRepository = mock(ResortRepository.class);
        Resort high1 = resort("HIGH1", "하이원");
        Resort unknown = resort("NO_LOCATION", "좌표 없는 리조트");
        when(resortRepository.findServiceResorts()).thenReturn(List.of(high1, unknown));
        client = mock(OpenMeteoForecastClient.class);
        service = new WeeklyWeatherService(resortRepository, client, Runnable::run, clock);
    }

    @Test
    @DisplayName("좌표가 있는 리조트만 이름과 고도를 붙여 오늘부터 7일을 준다")
    void returnsSevenDaysForResortsWithLocation() {
        when(client.fetch(anyList()))
                .thenReturn(Map.of("HIGH1", located(LocalDate.of(2026, 12, 11))));

        WeeklyWeatherResponse response = service.getWeeklyWeather().orElseThrow();

        assertThat(response.stale()).isFalse();
        assertThat(response.resorts())
                .extracting(ResortForecast::resortCode)
                .containsExactly("HIGH1");
        ResortForecast high1 = response.resorts().getFirst();
        assertThat(high1.name()).isEqualTo("하이원");
        assertThat(high1.summitElevation()).isGreaterThan(high1.baseElevation());
        assertThat(high1.days()).hasSize(WeeklyWeatherService.DAYS);
        assertThat(high1.days().getFirst().date()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(high1.humidity()).isEqualTo(72);
    }

    @Test
    @DisplayName("1시간 안에 다시 요청하면 외부 호출 없이 저장된 값을 준다")
    void freshValueIsServedWithoutFetching() {
        when(client.fetch(anyList()))
                .thenReturn(Map.of("HIGH1", located(LocalDate.of(2026, 12, 11))));

        service.getWeeklyWeather();
        clock.advance(Duration.ofMinutes(59));
        service.getWeeklyWeather();

        verify(client, times(1)).fetch(anyList());
    }

    @Test
    @DisplayName("1시간이 지나면 저장된 값을 주면서 한 번 갱신한다")
    void agingValueTriggersRefresh() {
        when(client.fetch(anyList()))
                .thenReturn(Map.of("HIGH1", located(LocalDate.of(2026, 12, 11))));

        service.getWeeklyWeather();
        clock.advance(Duration.ofHours(1));
        service.getWeeklyWeather();

        verify(client, times(2)).fetch(anyList());
    }

    @Test
    @DisplayName("갱신이 실패하면 직전 값을 stale로 주고, 5분 동안 다시 부르지 않는다")
    void failedRefreshServesStaleAndBacksOff() {
        when(client.fetch(anyList()))
                .thenReturn(Map.of("HIGH1", located(LocalDate.of(2026, 12, 11))))
                .thenThrow(new WeatherFetchException("외부 호출 실패"));

        service.getWeeklyWeather();
        clock.advance(Duration.ofHours(2));
        WeeklyWeatherResponse afterFailure = service.getWeeklyWeather().orElseThrow();
        clock.advance(Duration.ofMinutes(4));
        WeeklyWeatherResponse duringBackoff = service.getWeeklyWeather().orElseThrow();

        // 실패한 갱신 요청이 응답을 만들 때는 아직 이전 스냅샷을 읽는다. 다음 요청부터 stale이 보인다.
        assertThat(afterFailure.resorts()).isNotEmpty();
        assertThat(duringBackoff.stale()).isTrue();
        verify(client, times(2)).fetch(anyList());
    }

    @Test
    @DisplayName("처음부터 실패하면 빈 값을 주고, 5분 동안 다시 부르지 않는다")
    void firstFailureReturnsEmptyAndBacksOff() {
        when(client.fetch(anyList())).thenThrow(new WeatherFetchException("외부 호출 실패"));

        assertThat(service.getWeeklyWeather()).isEmpty();
        clock.advance(Duration.ofMinutes(4));
        assertThat(service.getWeeklyWeather()).isEmpty();
        verify(client, times(1)).fetch(anyList());

        clock.advance(Duration.ofMinutes(1));
        service.getWeeklyWeather();
        verify(client, times(2)).fetch(anyList());
    }

    @Test
    @DisplayName("6시간 넘게 갱신하지 못한 값은 내보내지 않는다")
    void expiredValueIsNotServed() {
        when(client.fetch(anyList()))
                .thenReturn(Map.of("HIGH1", located(LocalDate.of(2026, 12, 11))))
                .thenThrow(new WeatherFetchException("외부 호출 실패"));

        service.getWeeklyWeather();
        clock.advance(Duration.ofHours(6));

        assertThat(service.getWeeklyWeather()).isEmpty();
    }

    @Test
    @DisplayName("자정을 넘기면 어제 날짜를 빼고 오늘부터 보여 준다")
    void dropsYesterdayAfterMidnight() {
        // 2026-12-11 23:30 KST에 받은 값
        clock.set(Instant.parse("2026-12-11T14:30:00Z"));
        when(client.fetch(anyList()))
                .thenReturn(Map.of("HIGH1", located(LocalDate.of(2026, 12, 11))));
        service.getWeeklyWeather();

        clock.advance(Duration.ofMinutes(40));
        WeeklyWeatherResponse response = service.getWeeklyWeather().orElseThrow();

        // 자정을 넘겨 날짜를 자를 때도 지금 습도는 그대로 넘어간다.
        assertThat(response.resorts().getFirst().humidity()).isEqualTo(72);
        List<DailyForecast> days = response.resorts().getFirst().days();
        assertThat(days.getFirst().date()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(days).hasSize(WeeklyWeatherService.DAYS);
    }

    @Test
    @DisplayName("좌표가 있는 서비스 리조트가 없으면 외부 호출 없이 빈 목록을 준다")
    void noLocationsMeansNoFetch() {
        Resort unknown = resort("NO_LOCATION", "좌표 없는 리조트");
        when(resortRepository.findServiceResorts()).thenReturn(List.of(unknown));

        WeeklyWeatherResponse response = service.getWeeklyWeather().orElseThrow();

        assertThat(response.resorts()).isEmpty();
        verify(client, never()).fetch(anyList());
    }

    @Test
    @DisplayName("리조트 조회가 실패해도 예외 없이 빈 값을 주고, 5분 동안 다시 조회하지 않는다")
    void repositoryFailureBacksOff() {
        when(resortRepository.findServiceResorts()).thenThrow(new IllegalStateException("DB 오류"));

        assertThat(service.getWeeklyWeather()).isEmpty();
        clock.advance(Duration.ofMinutes(4));
        assertThat(service.getWeeklyWeather()).isEmpty();

        verify(resortRepository, times(1)).findServiceResorts();
        verify(client, never()).fetch(anyList());
    }

    @Test
    @DisplayName("값이 없을 때 두 요청이 동시에 와도 외부 호출은 한 번만 나간다")
    void concurrentFirstLoadFetchesOnce() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(client.fetch(anyList()))
                .thenAnswer(
                        invocation -> {
                            entered.countDown();
                            release.await(5, TimeUnit.SECONDS);
                            return Map.of("HIGH1", located(LocalDate.of(2026, 12, 11)));
                        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Optional<WeeklyWeatherResponse>> first = pool.submit(service::getWeeklyWeather);
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            AtomicReference<Thread> secondThread = new AtomicReference<>();
            Future<Optional<WeeklyWeatherResponse>> second =
                    pool.submit(
                            () -> {
                                secondThread.set(Thread.currentThread());
                                return service.getWeeklyWeather();
                            });
            // 두 번째 요청이 잠금 앞에서 기다리는 것을 확인한 뒤 첫 수집을 끝낸다.
            awaitWaiting(secondThread);
            release.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).isPresent();
            assertThat(second.get(5, TimeUnit.SECONDS)).isPresent();
        } finally {
            pool.shutdownNow();
        }
        verify(client, times(1)).fetch(anyList());
    }

    @Test
    @DisplayName("실행기가 미리 갱신을 거절해도 다음 요청에서 다시 갱신을 시도한다")
    void rejectedRefreshIsRetriedOnNextRequest() {
        AtomicInteger submissions = new AtomicInteger();
        Executor rejectFirst =
                task -> {
                    if (submissions.incrementAndGet() == 1) {
                        throw new RejectedExecutionException("가득 참");
                    }
                    task.run();
                };
        service = new WeeklyWeatherService(resortRepository, client, rejectFirst, clock);
        when(client.fetch(anyList()))
                .thenReturn(Map.of("HIGH1", located(LocalDate.of(2026, 12, 11))));

        service.getWeeklyWeather();
        clock.advance(Duration.ofHours(1));
        service.getWeeklyWeather();
        service.getWeeklyWeather();

        assertThat(submissions.get()).isEqualTo(2);
        verify(client, times(2)).fetch(anyList());
    }

    private static void awaitWaiting(AtomicReference<Thread> thread) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Thread current = thread.get();
            if (current != null
                    && (current.getState() == Thread.State.WAITING
                            || current.getState() == Thread.State.TIMED_WAITING)) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("두 번째 요청이 잠금에서 기다리지 않았습니다.");
    }

    private static List<DailyForecast> days(LocalDate first) {
        return IntStream.range(0, OpenMeteoForecastClient.FORECAST_DAYS)
                .mapToObj(
                        offset ->
                                new DailyForecast(
                                        first.plusDays(offset),
                                        71,
                                        80,
                                        new DailyForecast.Temperature(-3.0, 1.0),
                                        new DailyForecast.Temperature(-8.0, -4.0),
                                        2.5,
                                        null,
                                        null))
                .toList();
    }

    private static LocationForecast located(LocalDate first) {
        return new LocationForecast(72, days(first));
    }

    private static Resort resort(String code, String name) {
        Resort resort = mock(Resort.class);
        when(resort.getCode()).thenReturn(code);
        when(resort.getName()).thenReturn(name);
        return resort;
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
