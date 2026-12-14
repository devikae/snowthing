package com.ikae.snowthing.domain.push.entity;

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
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 앱이 설치된 기기 하나의 Expo 푸시 토큰(IKA-149). 저장과 갱신은 {@code AppPushDeviceRepository.upsert} 한 문장으로 하고, 엔티티는
 * 발송할 때 읽기만 한다.
 *
 * <p>회원은 연관 대신 ID로 둔다. 발송은 트랜잭션 밖 비동기 스레드에서 돌아 지연 로딩을 쓸 수 없다.
 */
@Entity
@Table(
        name = "app_push_device",
        uniqueConstraints =
                @UniqueConstraint(name = "uk_app_push_device_token", columnNames = "token"),
        indexes =
                @Index(name = "idx_app_push_device_member", columnList = "member_id,last_used_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppPushDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "app_push_device_id")
    private Long id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    /** Expo 토큰은 대소문자를 구분한다. 기본 정렬(_ci)이면 대소문자만 다른 토큰이 한 행으로 합쳐진다. */
    @Column(
            nullable = false,
            length = 255,
            columnDefinition = "VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String token;

    @Column(nullable = false, length = 10)
    private String platform;

    @Column(name = "app_version", length = 32)
    private String appVersion;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_used_at", nullable = false)
    private LocalDateTime lastUsedAt;
}
