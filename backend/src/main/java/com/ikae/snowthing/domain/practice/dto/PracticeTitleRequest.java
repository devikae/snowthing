package com.ikae.snowthing.domain.practice.dto;

import jakarta.validation.constraints.Size;

/** skillCode가 null이면 대표 칭호를 뗀다. */
public record PracticeTitleRequest(@Size(max = 60) String skillCode) {}
