package com.ikae.snowthing.domain.firstcome.service;

import java.time.LocalDateTime;

import com.ikae.snowthing.domain.firstcome.entity.FirstComeEvent;

/** 캐시에 두는 이벤트 정보. 이벤트는 만든 뒤 바뀌지 않으므로 오래 둬도 된다. */
public record FirstComeEventView(
        Long id,
        String title,
        int capacity,
        LocalDateTime opensAt,
        LocalDateTime closesAt,
        LocalDateTime joinedBefore) {

    public static FirstComeEventView from(FirstComeEvent event) {
        return new FirstComeEventView(
                event.getId(),
                event.getTitle(),
                event.getCapacity(),
                event.getOpensAt(),
                event.getClosesAt(),
                event.getJoinedBefore());
    }
}
