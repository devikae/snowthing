package com.ikae.snowthing.domain.resortreport.entity;

import java.io.Serializable;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 파트너 미연결 사용자의 하루 제보 수 (086). 회원 제보는 회원 행을 잠가 하루 5건을 지키지만 이 제보는 잠글 회원이 없어, (출처, 키, KST 날짜) 한 행을
 * 조건부로 올려 같은 키의 동시 요청을 줄 세운다. 쓰기는 {@code ResortReportGuestQuotaRepository}가 JDBC로 한다. 이 엔티티는 스키마
 * 대조용이다.
 */
@Entity
@Table(name = "resort_report_guest_quota")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ResortReportGuestQuota {

    @EmbeddedId private Key id;

    @Column(name = "report_count", nullable = false)
    private int reportCount;

    @Embeddable
    @Getter
    @EqualsAndHashCode
    @NoArgsConstructor(access = AccessLevel.PROTECTED)
    public static class Key implements Serializable {

        @Column(name = "source", nullable = false, length = 20)
        private String source;

        @Column(
                name = "partner_user_key",
                nullable = false,
                length = 64,
                columnDefinition = "VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
        private String partnerUserKey;

        @Column(name = "quota_date", nullable = false)
        private LocalDate quotaDate;
    }
}
