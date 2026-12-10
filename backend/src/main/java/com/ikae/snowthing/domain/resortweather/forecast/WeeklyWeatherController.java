package com.ikae.snowthing.domain.resortweather.forecast;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class WeeklyWeatherController {

    private static final CacheControl WEEKLY_CACHE =
            CacheControl.maxAge(Duration.ofMinutes(10))
                    .cachePublic()
                    .staleWhileRevalidate(Duration.ofMinutes(30));

    private final WeeklyWeatherService weeklyWeatherService;

    /** 공개 API. 리조트 전체 7일 예보를 한 번에 준다. 값이 없으면 204로 응답하고 프론트는 안내 문구를 보여 준다. */
    @GetMapping("/api/v1/public/weekly-weather")
    public ResponseEntity<WeeklyWeatherResponse> getWeeklyWeather() {
        return weeklyWeatherService
                .getWeeklyWeather()
                .map(weather -> ResponseEntity.ok().cacheControl(WEEKLY_CACHE).body(weather))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
