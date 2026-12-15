package com.ikae.snowthing.domain.firstcome.dto;

import java.time.LocalDateTime;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 시각은 KST. 시작 이상, 마감 미만에 신청을 받는다. */
public record FirstComeEventCreateRequest(
        @NotBlank @Size(max = 100) String title,
        @Min(1) @Max(10_000) int capacity,
        @NotNull LocalDateTime opensAt,
        @NotNull LocalDateTime closesAt) {}
