package com.ikae.snowthing.domain.resortweather.source;

/**
 * 리조트의 베이스와 정상 지점. 베이스 좌표는 기상청 격자 계산에도 쓴다. 고도는 Open-Meteo가 기온을 보정하는 기준이다.
 *
 * @param code 리조트 마스터 코드
 */
public record ResortLocation(String code, Point base, Point summit) {

    public record Point(double latitude, double longitude, int elevation) {}
}
