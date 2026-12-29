package com.ikae.snowthing.domain.firstcome.dto;

import java.time.LocalDateTime;

/**
 * 선착순 이벤트 상태.
 *
 * @param status UPCOMING(시작 전), OPEN(신청 중), SOLD_OUT(정원 참), CLOSED(마감)
 * @param joinedBefore 이 시각 전에 가입한 회원만 신청할 수 있다
 * @param taken 지금까지 당첨된 수. 레디스 값이고, 레디스를 못 읽으면 기록된 당첨 수다
 */
public record FirstComeEventResponse(
        Long id,
        String title,
        int capacity,
        long taken,
        long remaining,
        LocalDateTime opensAt,
        LocalDateTime closesAt,
        LocalDateTime joinedBefore,
        String status) {}
