package com.ikae.snowthing.domain.practice.dto;

/** 기술 하나의 연습한 날 수와 단계(0~5). 열린 기술 중 한 번이라도 연습한 기술만 담는다. */
public record PracticeProgressResponse(String code, long days, int level) {}
