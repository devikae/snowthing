package com.ikae.snowthing.domain.resortweather.forecast;

import java.time.LocalDate;

/**
 * 하루 예보. 값이 비어 오는 날(예보 기간 끝)이 있어 숫자는 모두 null을 허용한다.
 *
 * @param weatherCode WMO 날씨 코드. 화면 문구와 아이콘은 프론트가 정한다
 * @param snowfallCm 정상 지점의 하루 강설량(cm)
 */
public record DailyForecast(
        LocalDate date,
        Integer weatherCode,
        Integer precipitationProbability,
        Temperature base,
        Temperature summit,
        Double snowfallCm) {

    public record Temperature(Double min, Double max) {}
}
