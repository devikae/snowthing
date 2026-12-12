package com.ikae.snowthing.domain.practice.dto;

/** 공유 페이지의 칭호 하나. 연습한 날 많은 순, 대표 칭호가 맨 앞이다. */
public record PracticeTitleItem(String code, String name, long days, int level) {}
