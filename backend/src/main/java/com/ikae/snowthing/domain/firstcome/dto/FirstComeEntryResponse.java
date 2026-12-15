package com.ikae.snowthing.domain.firstcome.dto;

/**
 * 신청 결과.
 *
 * @param result WON(이번에 당첨), ALREADY_WON(이미 당첨, 순번 그대로), SOLD_OUT(정원 참)
 * @param rank 당첨 순번(1부터). SOLD_OUT이면 null
 */
public record FirstComeEntryResponse(Long eventId, String result, Integer rank) {}
