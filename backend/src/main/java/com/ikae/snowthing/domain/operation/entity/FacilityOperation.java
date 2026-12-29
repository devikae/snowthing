package com.ikae.snowthing.domain.operation.entity;

import java.time.LocalDateTime;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 리프트나 슬로프 하나의 현재 운행 상태 (082). 관리자가 처음 바꿀 때 생긴다.
 *
 * <p>lift_id와 slope_id를 함께 가리켜 FK를 두지 않는다. 리조트 소속은 서비스가 저장 전에 확인한다.
 */
@Entity
@Table(
        name = "facility_operation",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_facility_operation_target",
                        columnNames = {"facility_type", "facility_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FacilityOperation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "facility_operation_id")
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

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "updated_by_member_id")
    private Long updatedByMemberId;

    public FacilityOperation(Long resortId, FacilityType facilityType, Long facilityId) {
        this.resortId = resortId;
        this.facilityType = facilityType;
        this.facilityId = facilityId;
    }

    /** 값이 바뀌었으면 시각과 관리자를 남기고 true. 같은 값이면 아무것도 바꾸지 않는다. */
    public boolean change(
            OperationStatus day,
            OperationStatus night,
            String reason,
            LocalDateTime now,
            Long memberId) {
        if (id != null
                && dayStatus == day
                && nightStatus == night
                && Objects.equals(this.reason, reason)) {
            return false;
        }
        this.dayStatus = day;
        this.nightStatus = night;
        this.reason = reason;
        this.updatedAt = now;
        this.updatedByMemberId = memberId;
        return true;
    }
}
