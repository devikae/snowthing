package com.ikae.snowthing.domain.firstcome.dto;

/** 내 당첨 여부. 당첨이 아니면 won=false, rank=null. */
public record FirstComeMyResultResponse(Long eventId, boolean won, Integer rank) {}
