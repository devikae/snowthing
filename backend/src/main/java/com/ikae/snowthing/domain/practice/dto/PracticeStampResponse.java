package com.ikae.snowthing.domain.practice.dto;

import java.time.LocalDate;

/** 취소할 수 있는 최근 도장 하나. 본인 화면에만 준다. */
public record PracticeStampResponse(String skillCode, LocalDate date) {}
