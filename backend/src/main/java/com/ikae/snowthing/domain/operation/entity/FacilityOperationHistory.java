package com.ikae.snowthing.domain.operation.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 운행 상태 변경 이력 (082). 바뀐 뒤 값을 한 줄씩 쌓고 지우지 않는다. */
@Entity
@Table(name = "facility_operation_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FacilityOperationHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "facility_operation_history_id")
    private Long id;

    @Column(name = "resort_id", nullable = false)
    private Long resortId;

    @Enumerated(EnumType.STRING)
    @Column(name = "facility_type", nullable = false, length = 10)
    private FacilityType facilityType;

    @Column(name = "facility_id", nullable = false)
    private Long facilityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_status", nullable = false, length = 20)
    private OperationStatus dayStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "night_status", length = 20)
    private OperationStatus nightStatus;

    @Column(name = "reason", length = 100)
    private String reason;

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;

    @Column(name = "changed_by_member_id")
    private Long changedByMemberId;

    public static FacilityOperationHistory of(FacilityOperation operation) {
        FacilityOperationHistory history = new FacilityOperationHistory();
        history.resortId = operation.getResortId();
        history.facilityType = operation.getFacilityType();
        history.facilityId = operation.getFacilityId();
        history.dayStatus = operation.getDayStatus();
        history.nightStatus = operation.getNightStatus();
        history.reason = operation.getReason();
        history.changedAt = operation.getUpdatedAt();
        history.changedByMemberId = operation.getUpdatedByMemberId();
        return history;
    }
}
