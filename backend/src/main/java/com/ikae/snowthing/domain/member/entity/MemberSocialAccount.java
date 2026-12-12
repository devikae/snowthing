package com.ikae.snowthing.domain.member.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import com.ikae.snowthing.global.common.BaseTimeEntity;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(
        name = "member_social_account",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_member_social_provider_user",
                    columnNames = {"provider", "provider_user_id"}),
            @UniqueConstraint(
                    name = "uk_member_social_member_provider",
                    columnNames = {"member_id", "provider"})
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberSocialAccount extends BaseTimeEntity {

    public static final String PROVIDER_USER_UNIQUE_CONSTRAINT = "uk_member_social_provider_user";
    public static final String MEMBER_PROVIDER_UNIQUE_CONSTRAINT =
            "uk_member_social_member_provider";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "social_account_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 20)
    private SocialProvider provider;

    @Column(name = "provider_user_id", nullable = false, length = 100)
    private String providerUserId;

    @Column(name = "provider_email", nullable = false, length = 100)
    private String providerEmail;

    @Column(name = "connected_at", nullable = false)
    private LocalDateTime connectedAt;

    /** 탈퇴, 연결 해제 때 철회할 제공자 리프레시 토큰(IKA-150 Apple). ProviderTokenCipher로 암호화한 값이다. */
    @Column(name = "provider_refresh_token", length = 512)
    private String providerRefreshToken;

    @Builder
    public MemberSocialAccount(
            Member member,
            SocialProvider provider,
            String providerUserId,
            String providerEmail,
            LocalDateTime connectedAt,
            String providerRefreshToken) {
        this.member = member;
        this.provider = provider;
        this.providerUserId = providerUserId;
        this.providerEmail = providerEmail;
        this.connectedAt = connectedAt != null ? connectedAt : LocalDateTime.now();
        this.providerRefreshToken = providerRefreshToken;
    }

    /** 다시 로그인해 새 리프레시 토큰을 받으면 바꿔 둔다. 철회는 가장 최근 토큰으로 한다. */
    public void updateProviderRefreshToken(String encryptedToken) {
        this.providerRefreshToken = encryptedToken;
    }
}
