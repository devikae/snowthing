package com.ikae.snowthing.domain.auth.service;

import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.token.MemberAuthRevoker;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;

import lombok.RequiredArgsConstructor;

/**
 * 브라우저에 로그인 상태를 만든다. IKA-139로 세션과 로그인 유지 쿠키 없이 액세스, 리프레시 쿠키만 내려준다. 비밀번호 로그인과 같은 순서다.
 *
 * <p>소셜 로그인 콜백과 가입 완료가 쓰던 코드를 꺼냈다(IKA-148).
 */
@Component
@RequiredArgsConstructor
public class WebLoginSession {

    private final AuthService authService;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final MemberAuthRevoker memberAuthRevoker;

    /**
     * @param authenticatedAt 본인이 로그인한 시각. 방금 로그인했으면 지금, 이전 로그인을 이어받으면 그 시각이다
     */
    public void establish(
            Member member,
            Instant authenticatedAt,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        tokenCookieIssuer.issueOnLogin(httpRequest, httpResponse, member, authenticatedAt);
        // 인증과 발급 사이에 정지가 끼면 방금 만든 토큰을 지운다. 이유는 AuthService.ensureStillActive 참고.
        try {
            authService.ensureStillActive(member.getPublicId());
        } catch (CustomException exception) {
            memberAuthRevoker.revokeAll(member.getPublicId());
            tokenCookieIssuer.clearCookies(httpResponse);
            throw exception;
        }
    }
}
