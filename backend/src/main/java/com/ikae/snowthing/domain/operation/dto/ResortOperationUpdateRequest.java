package com.ikae.snowthing.domain.operation.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.ikae.snowthing.domain.operation.entity.FacilityType;
import com.ikae.snowthing.domain.operation.entity.OperationStatus;

/** 바꿀 시설만 보낸다. "전체 운행"은 화면이 모든 시설을 담아 보낸다. */
public record ResortOperationUpdateRequest(
        @NotEmpty @Size(max = 500) List<@Valid @NotNull Change> changes) {

    /**
     * @param nightStatus null이면 야간 정보를 비운다
     * @param reason 선택. 앞뒤 공백을 지우고 비었으면 null로 저장한다
     */
    public record Change(
            @NotNull FacilityType facilityType,
            @NotNull Long facilityId,
            @NotNull OperationStatus dayStatus,
            OperationStatus nightStatus,
            @Size(max = 100) String reason) {}
}
