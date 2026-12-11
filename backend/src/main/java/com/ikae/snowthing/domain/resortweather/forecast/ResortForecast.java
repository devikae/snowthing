package com.ikae.snowthing.domain.resortweather.forecast;

import java.time.LocalDate;
import java.util.List;

/** 리조트 한 곳의 날짜별 예보. 고도는 화면에 "베이스 750m"처럼 보여 준다. humidity는 베이스의 지금 습도(%)다. */
public record ResortForecast(
        String resortCode,
        String name,
        int baseElevation,
        int summitElevation,
        Integer humidity,
        List<DailyForecast> days) {

    /** 자정을 넘겨 캐시를 내보낼 때 어제 날짜가 맨 앞에 남지 않게 오늘부터 자른다. */
    ResortForecast upcoming(LocalDate today, int maxDays) {
        List<DailyForecast> upcoming =
                days.stream().filter(day -> !day.date().isBefore(today)).limit(maxDays).toList();
        return new ResortForecast(
                resortCode, name, baseElevation, summitElevation, humidity, upcoming);
    }
}
