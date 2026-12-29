package com.ikae.snowthing.domain.operation.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** 국내 리조트 전체의 리프트와 슬로프 운행 상태. 리조트는 표시 순서(display_order, id)대로 담는다. */
public record ResortOperationBoardResponse(
        OffsetDateTime generatedAt, List<ResortOperationResponse> resorts) {}
