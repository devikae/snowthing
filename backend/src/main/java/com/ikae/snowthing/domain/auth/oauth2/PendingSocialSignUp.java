package com.ikae.snowthing.domain.auth.oauth2;

import java.time.Instant;

import com.ikae.snowthing.domain.member.entity.SocialProvider;

/**
 * 동의를 마칠 때까지 서버(Redis)에만 두는 소셜 프로필(IKA-138). 클라이언트는 무작위 id만 가진다.
 *
 * @param appRedirectUri 앱 로그인(IKA-148)에서 시작한 가입이면 가입 뒤 1회용 코드를 보낼 앱 주소. 웹이면 null
 * @param codeChallenge 앱 가입이면 1회용 코드에 묶을 PKCE challenge
 * @param providerRefreshToken 탈퇴 때 철회할 제공자 리프레시 토큰(IKA-150 Apple). 없으면 null
 */
public record PendingSocialSignUp(
        SocialProvider provider,
        String providerUserId,
        String email,
        boolean emailAuthoritative,
        String nickname,
        String returnUrl,
        Instant expiresAt,
        String appRedirectUri,
        String codeChallenge,
        String providerRefreshToken) {

    public PendingSocialSignUp(
            SocialProvider provider,
            String providerUserId,
            String email,
            boolean emailAuthoritative,
            String nickname,
            String returnUrl,
            Instant expiresAt,
            String appRedirectUri,
            String codeChallenge) {
        this(
                provider,
                providerUserId,
                email,
                emailAuthoritative,
                nickname,
                returnUrl,
                expiresAt,
                appRedirectUri,
                codeChallenge,
                null);
    }

    public PendingSocialSignUp(
            SocialProvider provider,
            String providerUserId,
            String email,
            boolean emailAuthoritative,
            String nickname,
            String returnUrl,
            Instant expiresAt) {
        this(
                provider,
                providerUserId,
                email,
                emailAuthoritative,
                nickname,
                returnUrl,
                expiresAt,
                null,
                null,
                null);
    }

    public static PendingSocialSignUp of(
            OAuthUserProfile profile, String returnUrl, Instant expiresAt) {
        return of(profile, returnUrl, expiresAt, null, null);
    }

    public static PendingSocialSignUp of(
            OAuthUserProfile profile,
            String returnUrl,
            Instant expiresAt,
            String appRedirectUri,
            String codeChallenge) {
        return new PendingSocialSignUp(
                profile.provider(),
                profile.providerUserId(),
                profile.email(),
                profile.emailAuthoritative(),
                profile.nickname(),
                returnUrl,
                expiresAt,
                appRedirectUri,
                codeChallenge,
                profile.providerRefreshToken());
    }

    public OAuthUserProfile toProfile() {
        return new OAuthUserProfile(
                provider,
                providerUserId,
                email,
                emailAuthoritative,
                nickname,
                providerRefreshToken);
    }
}
