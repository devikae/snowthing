package com.ikae.snowthing.domain.auth.oauth2;

import java.time.Instant;

import com.ikae.snowthing.domain.member.entity.SocialProvider;

/**
 * 소셜 인가를 시작할 때 만든 state 하나. 서명한 쿠키({@link OAuthStateCookie})에 담겨 콜백까지 간다(IKA-138).
 *
 * @param linkMemberId 있으면 로그인이 아니라 그 회원에게 소셜 계정을 연결하는 요청이다
 */
public record OAuthAuthorizationState(
        SocialProvider provider,
        String state,
        String returnUrl,
        Instant expiresAt,
        Long linkMemberId) {}
