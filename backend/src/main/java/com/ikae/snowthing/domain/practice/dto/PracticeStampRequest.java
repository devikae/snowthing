package com.ikae.snowthing.domain.practice.dto;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PracticeStampRequest(
        @NotBlank(message = "기술을 골라 주세요.") @Size(max = 60) String skillCode,
        @NotNull(message = "연습한 날짜를 골라 주세요.") LocalDate date) {}
