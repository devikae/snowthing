package com.ikae.snowthing.domain.resortweather.forecast;

import java.util.List;

/**
 * 리조트 한 곳의 외부 응답을 정리한 값. 지금 습도는 리조트에 하나라 날짜별 예보와 나눠 둔다.
 *
 * @param humidity 베이스 지점의 지금 상대 습도(%). 수집 시각 기준이라 캐시만큼 늦을 수 있다
 */
public record LocationForecast(Integer humidity, List<DailyForecast> days) {}
