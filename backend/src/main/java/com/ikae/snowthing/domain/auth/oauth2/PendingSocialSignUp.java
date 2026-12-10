package com.ikae.snowthing.domain.auth.oauth2;

import java.time.Instant;

import com.ikae.snowthing.domain.member.entity.SocialProvider;

/** 동의를 마칠 때까지 서버(Redis)에만 두는 소셜 프로필(IKA-138). 클라이언트는 무작위 id만 가진다. */
public record PendingSocialSignUp(
        SocialProvider provider,
        String providerUserId,
        String email,
        boolean emailAuthoritative,
        String nickname,
        String returnUrl,
        Instant expiresAt) {

    public static PendingSocialSignUp of(
            OAuthUserProfile profile, String returnUrl, Instant expiresAt) {
        return new PendingSocialSignUp(
                profile.provider(),
                profile.providerUserId(),
                profile.email(),
                profile.emailAuthoritative(),
                profile.nickname(),
                returnUrl,
                expiresAt);
    }

    public OAuthUserProfile toProfile() {
        return new OAuthUserProfile(provider, providerUserId, email, emailAuthoritative, nickname);
    }
}
