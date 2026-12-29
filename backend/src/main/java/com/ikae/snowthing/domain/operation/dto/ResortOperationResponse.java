package com.ikae.snowthing.domain.operation.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 리조트 한 곳의 운행 상태.
 *
 * @param resortCode 안정된 식별자(대문자, 밑줄). 바꾸지 않는다
 * @param latitude 리조트 대표 좌표(카풀 길찾기 도착점). 없으면 null
 * @param lastUpdatedAt 이 리조트 시설 중 가장 최근 수정 시각. 한 번도 넣지 않았으면 null
 * @param stale 오늘(KST) 수정이 하나도 없으면 true
 * @param openSlopeCount 주간이나 야간 중 하나라도 OPEN인 슬로프 수
 */
public record ResortOperationResponse(
        String resortCode,
        String resortName,
        String regionName,
        BigDecimal latitude,
        BigDecimal longitude,
        OffsetDateTime lastUpdatedAt,
        boolean stale,
        int openSlopeCount,
        int totalSlopeCount,
        int openLiftCount,
        int totalLiftCount,
        List<FacilityOperationItem> lifts,
        List<FacilityOperationItem> slopes) {}
