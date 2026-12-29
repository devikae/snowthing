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
 * 파트너에 보낼 알림(079). 탈퇴나 연결 해제와 같은 트랜잭션에서 한 행을 쓴다(Transactional Outbox). 쓰기는 {@code
 * PartnerWebhookOutboxRepository}가 JDBC로 한다. 이 엔티티는 테스트 스키마(create-drop)와 운영 validate용 정의다.
 */
@Entity
@Table(
        name = "partner_webhook_outbox",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_partner_webhook_outbox_event",
                        columnNames = {"event_id"}),
        indexes =
                @Index(
                        name = "idx_partner_webhook_outbox_due",
                        columnList = "status,due_at,outbox_id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PartnerWebhookOutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "outbox_id")
    private Long id;

    @Column(name = "event_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String eventId;

    @Column(name = "client_id", nullable = false, length = 50)
    private String clientId;

    @Column(name = "event_type", nullable = false, length = 30)
    private String eventType;

    @Column(
            name = "subject",
            nullable = false,
            length = 64,
            columnDefinition = "VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String subject;

    @Column(name = "connected_at", nullable = false)
    private LocalDateTime connectedAt;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "due_at", nullable = false)
    private LocalDateTime dueAt;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "claim_token", length = 36, columnDefinition = "CHAR(36)")
    private String claimToken;

    @Column(name = "last_error_code", length = 100)
    private String lastErrorCode;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
