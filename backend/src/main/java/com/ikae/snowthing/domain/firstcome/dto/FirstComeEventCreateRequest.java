package com.ikae.snowthing.domain.firstcome.dto;

import java.time.LocalDateTime;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 시각은 KST. 시작 이상, 마감 미만에 신청을 받는다.
 *
 * @param joinedBefore 이 시각 전에 가입한 회원만 신청한다. 비우면 이벤트를 만든 시각이다. 정할 때는 시작 시각보다 늦을 수 없다
 */
public record FirstComeEventCreateRequest(
        @NotBlank @Size(max = 100) String title,
        @Min(1) @Max(10_000) int capacity,
        @NotNull LocalDateTime opensAt,
        @NotNull LocalDateTime closesAt,
        LocalDateTime joinedBefore) {}
