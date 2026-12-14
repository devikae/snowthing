package com.ikae.snowthing.domain.resortweather.forecast;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param fetchedAt Open-Meteo에서 받은 시각(KST)
 * @param stale 갱신이 실패해 직전 값을 내보내는 중이면 true
 */
public record WeeklyWeatherResponse(
        OffsetDateTime fetchedAt, boolean stale, List<ResortForecast> resorts) {}
