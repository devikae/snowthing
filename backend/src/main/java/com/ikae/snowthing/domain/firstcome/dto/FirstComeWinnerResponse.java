package com.ikae.snowthing.domain.firstcome.dto;

import java.time.LocalDateTime;

/** 관리자용 당첨 기록. 스트림 소비자가 MySQL에 적은 것만 나온다. */
public record FirstComeWinnerResponse(int rank, Long memberId, LocalDateTime wonAt) {}
