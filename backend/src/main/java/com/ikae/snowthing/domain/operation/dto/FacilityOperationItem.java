package com.ikae.snowthing.domain.operation.dto;

import java.time.OffsetDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 리프트나 슬로프 하나.
 *
 * @param id lift_id 또는 slope_id. 같은 시설이면 바뀌지 않는다
 * @param difficulty 슬로프만. BEGINNER, INTERMEDIATE, ADVANCED, EXPERT. 리프트는 null
 * @param dayStatus OPEN, PREPARING, CLOSED, UNKNOWN(넣은 적 없음)
 * @param nightStatus OPEN, PREPARING, CLOSED, UNKNOWN(야간 정보를 넣지 않음)
 * @param updatedAt 마지막 수정 시각. 넣은 적 없으면 null
 * @param stale 오늘(KST) 수정하지 않았으면 true
 * @param updatedBy 관리자 API에서만 채운다(수정한 관리자 닉네임). 공개 API에는 없다
 */
public record FacilityOperationItem(
        Long id,
        String name,
        String difficulty,
        String dayStatus,
        String nightStatus,
        String reason,
        OffsetDateTime updatedAt,
        boolean stale,
        @JsonInclude(JsonInclude.Include.NON_NULL) String updatedBy) {

    public boolean open() {
        return "OPEN".equals(dayStatus) || "OPEN".equals(nightStatus);
    }
}
