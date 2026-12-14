package com.ikae.snowthing.domain.point.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 포인트 적립 요청 (071). 적립 대상 사건 하나에 행 하나다. 쓰기는 {@code PointOutboxRepository}가 JDBC로 한다. 이 엔티티는 테스트
 * 스키마(create-drop)와 운영 validate용 스키마 정의다.
 */
@Entity
@Table(
        name = "point_outbox",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_point_outbox_event",
                        columnNames = {"event_id"}),
        indexes = @Index(name = "idx_point_outbox_due", columnList = "status,due_at,outbox_id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointOutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "outbox_id")
    private Long id;

    @Column(name = "event_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 30)
    private String eventType;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "comment_id", nullable = false)
    private Long commentId;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    @Column(name = "payload_version", nullable = false)
    private int payloadVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PointOutboxStatus status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "due_at", nullable = false)
    private LocalDateTime dueAt;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "claim_token", length = 36, columnDefinition = "CHAR(36)")
    private String claimToken;

    @Column(name = "sqs_message_id", length = 100)
    private String sqsMessageId;

    @Column(name = "last_error_code", length = 100)
    private String lastErrorCode;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
