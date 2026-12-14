package com.ikae.snowthing.domain.admin.dto;

/**
 * 메인 주간 날씨 자리 (IKA-144). 상단은 개장 D-DAY 배너가 꺼져 있을 때 그 자리, 중간은 게시판 아래(오늘의 설질 위), 하단은 메인 맨 끝, 숨김은 메인에서
 * 뺀다.
 */
public enum WeatherPlacement {
    TOP,
    MIDDLE,
    BOTTOM,
    HIDDEN
}
