package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.ikae.snowthing.domain.aianswer.service.LiveResortEvidence.Lookup;
import com.ikae.snowthing.domain.resortweather.dto.ResortWeatherResponse;
import com.ikae.snowthing.domain.resortweather.forecast.DailyForecast;
import com.ikae.snowthing.domain.resortweather.forecast.ResortForecast;
import com.ikae.snowthing.domain.resortweather.forecast.WeeklyWeatherResponse;
import com.ikae.snowthing.domain.resortweather.forecast.WeeklyWeatherService;
import com.ikae.snowthing.domain.resortweather.service.ResortWeatherService;
import com.ikae.snowthing.domain.slopestatus.dto.SlopeStatusBoardResponse;
import com.ikae.snowthing.domain.slopestatus.dto.SlopeStatusBoardResponse.ResortSlopes;
import com.ikae.snowthing.domain.slopestatus.dto.SlopeStatusBoardResponse.Slope;
import com.ikae.snowthing.domain.slopestatus.service.SlopeStatusQueryService;

class LiveResortEvidenceTest {

    private static final OffsetDateTime OBSERVED =
            OffsetDateTime.parse("2026-12-29T14:00:00+09:00");

    private final ResortWeatherService weather = mock(ResortWeatherService.class);
    private final WeeklyWeatherService forecast = mock(WeeklyWeatherService.class);
    private final SlopeStatusQueryService slopes = mock(SlopeStatusQueryService.class);
    private final LiveResortEvidence live = new LiveResortEvidence(weather, forecast, slopes);

    @BeforeEach
    void setUp() {
        when(weather.getStoredWeather(anyString())).thenReturn(Optional.empty());
        when(weather.getWeather(anyString())).thenReturn(Optional.empty());
        when(forecast.getStoredWeeklyWeather()).thenReturn(Optional.empty());
        when(forecast.getWeeklyWeather()).thenReturn(Optional.empty());
        ResortSlopes high1 = mock(ResortSlopes.class);
        when(high1.resortCode()).thenReturn("HIGH1");
        when(high1.collectedAt()).thenReturn(OBSERVED);
        when(high1.totalSlopeCount()).thenReturn(2);
        when(high1.openSlopeCount()).thenReturn(1);
        Slope open = slope("아테나", true);
        Slope closed = slope("제우스", false);
        when(high1.slopes()).thenReturn(List.of(open, closed));
        SlopeStatusBoardResponse board = mock(SlopeStatusBoardResponse.class);
        when(board.resorts()).thenReturn(List.of(high1));
        when(slopes.getBoard()).thenReturn(board);
    }

    @ParameterizedTest
    @CsvSource({
        "하이원 날씨 어때, true",
        "용평 내일 눈 와?, true",
        "휘팍 슬로프 몇 개 열었어, true",
        "지금 슬로프 많이 연 곳, true",
        "하이원 맛집 추천, false",
        "추운 날씨에 입을 옷, false",
        "카빙할 때 슬로프 고르는 법, false"
    })
    @DisplayName("리조트와 날씨, 슬로프를 함께 물은 질문만 고른다")
    void picksLiveQuestions(String question, boolean expected) {
        assertThat(live.asks(question)).isEqualTo(expected);
    }

    @Test
    @DisplayName("슬로프 근거에는 연 슬로프, 닫힌 슬로프, 기준 시각이 들어간다")
    void slopeText() {
        AnswerEvidence found = live.find("하이원 슬로프 몇 개 열었어", Lookup.STORED).getFirst();

        assertThat(found.evidenceId()).isEqualTo("LIVE:SLOPE:HIGH1");
        assertThat(found.text()).contains("2개 중 1개 운영", "12월 29일 14:00", "운영 중: 아테나", "닫힘: 제우스");
    }

    @Test
    @DisplayName("저장된 값만 읽을 때는 외부를 부를 수 있는 메서드를 쓰지 않는다")
    void storedLookupNeverFetches() {
        live.find("하이원 날씨", Lookup.STORED);

        verify(weather, never()).getWeather(anyString());
        verify(forecast, never()).getWeeklyWeather();
    }

    @Test
    @DisplayName("기온이 바뀌면 해시가 달라져 저장된 답변을 쓰지 않는다")
    void hashFollowsValue() {
        when(weather.getStoredWeather("HIGH1")).thenReturn(Optional.of(now("-5.0")));
        AnswerEvidence before = live.current("LIVE:WEATHER:HIGH1").orElseThrow();
        AnswerEvidence same = live.current("LIVE:WEATHER:HIGH1").orElseThrow();
        when(weather.getStoredWeather("HIGH1")).thenReturn(Optional.of(now("-7.5")));
        AnswerEvidence after = live.current("LIVE:WEATHER:HIGH1").orElseThrow();

        assertThat(before.text()).contains("하이원 기온 -5도, 맑음", "14:00 관측");
        assertThat(same.hash()).isEqualTo(before.hash());
        assertThat(after.hash()).isNotEqualTo(before.hash());
    }

    @Test
    @DisplayName("예보에는 오늘, 내일과 눈 소식이 들어간다")
    void forecastText() {
        LocalDate today = LocalDate.of(2026, 12, 29);
        ResortForecast high1 = mock(ResortForecast.class);
        when(high1.resortCode()).thenReturn("HIGH1");
        when(high1.days())
                .thenReturn(
                        List.of(
                                new DailyForecast(today, 0, 10, null, null, 0.0, null, null),
                                new DailyForecast(
                                        today.plusDays(1), 73, 80, null, null, 6.2, null, null)));
        WeeklyWeatherResponse week = mock(WeeklyWeatherResponse.class);
        when(week.resorts()).thenReturn(List.of(high1));
        when(forecast.getWeeklyWeather()).thenReturn(Optional.of(week));

        assertThat(live.find("하이원 내일 눈 와?", Lookup.MAY_FETCH).getFirst().text())
                .contains("12월 29일(오늘) 맑음", "12월 30일(내일) 눈, 강설 6.2cm, 강수확률 80%");
    }

    private static ResortWeatherResponse now(String temperature) {
        return new ResortWeatherResponse(
                "HIGH1", new BigDecimal(temperature), "맑음", OBSERVED, null, false);
    }

    private static Slope slope(String name, boolean open) {
        Slope slope = mock(Slope.class);
        when(slope.name()).thenReturn(name);
        when(slope.open()).thenReturn(open);
        return slope;
    }
}
