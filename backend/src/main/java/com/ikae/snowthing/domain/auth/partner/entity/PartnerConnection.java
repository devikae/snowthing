package com.ikae.snowthing.domain.auth.partner.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 회원이 다른 앱(파트너)에 동의한 기록(078). 회원과 클라이언트 한 쌍이 한 행이다. 연결을 끊거나 탈퇴하면 지우지 않고 {@code revoked_at}을 채운다.
 * 쓰기와 읽기는 {@code PartnerConnectionRepository}가 JDBC로 한다. 이 엔티티는 테스트 스키마(create-drop)와 운영 validate용
 * 정의다.
 */
@Entity
@Table(
        name = "partner_connection",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_partner_connection_member_client",
                    columnNames = {"member_id", "client_id"}),
            @UniqueConstraint(
                    name = "uk_partner_connection_subject",
                    columnNames = {"client_id", "subject"})
        },
        indexes =
                @Index(name = "idx_partner_connection_member", columnList = "member_id,revoked_at"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PartnerConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "partner_connection_id")
    private Long id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "client_id", nullable = false, length = 50)
    private String clientId;

    /** 파트너별 가명 ID(base64url). 대소문자를 구분한다. */
    @Column(
            name = "subject",
            nullable = false,
            length = 64,
            columnDefinition = "VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String subject;

    @Column(name = "scope", nullable = false, length = 100)
    private String scope;

    @Column(name = "consented_at", nullable = false)
    private LocalDateTime consentedAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "revoke_reason", length = 20)
    private String revokeReason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
