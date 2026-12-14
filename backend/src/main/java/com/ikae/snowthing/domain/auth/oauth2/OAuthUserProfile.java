package com.ikae.snowthing.domain.auth.oauth2;

import com.ikae.snowthing.domain.member.entity.SocialProvider;

/**
 * @param providerRefreshToken 탈퇴, 연결 해제 때 제공자 토큰을 철회하려고 저장하는 리프레시 토큰. 지금은 Apple만 있다(IKA-150)
 */
public record OAuthUserProfile(
        SocialProvider provider,
        String providerUserId,
        String email,
        boolean emailAuthoritative,
        String nickname,
        String providerRefreshToken) {

    public OAuthUserProfile(
            SocialProvider provider,
            String providerUserId,
            String email,
            boolean emailAuthoritative,
            String nickname) {
        this(provider, providerUserId, email, emailAuthoritative, nickname, null);
    }

    public OAuthUserProfile withNickname(String newNickname) {
        return new OAuthUserProfile(
                provider,
                providerUserId,
                email,
                emailAuthoritative,
                newNickname,
                providerRefreshToken);
    }
}
