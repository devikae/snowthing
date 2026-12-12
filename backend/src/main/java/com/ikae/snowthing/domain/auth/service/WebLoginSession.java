package com.ikae.snowthing.domain.auth.service;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.MemberSessionRegistry;
import com.ikae.snowthing.global.security.RecentAuthentication;
import com.ikae.snowthing.global.security.SnowthingRememberMeServices;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;

import lombok.RequiredArgsConstructor;

/**
 * 브라우저에 로그인 상태를 만든다. 세션, 로그인 유지 쿠키, 액세스와 리프레시 쿠키를 한 번에 내려준다.
 *
 * <p>소셜 로그인 콜백과 가입 완료가 쓰던 코드를 앱 웹뷰 로그인(IKA-148)도 쓰도록 꺼냈다.
 */
@Component
@RequiredArgsConstructor
public class WebLoginSession {

    private static final int DEFAULT_SESSION_TIMEOUT_SECONDS =
            (int) Duration.ofHours(1).toSeconds();

    private final SecurityContextRepository securityContextRepository;
    private final MemberSessionRegistry memberSessionRegistry;
    private final AuthService authService;
    private final SnowthingRememberMeServices rememberMeServices;
    private final TokenCookieIssuer tokenCookieIssuer;

    /**
     * @param authenticatedAt 본인이 로그인한 시각. 방금 로그인했으면 지금, 앱 웹뷰처럼 이전 로그인을 이어받으면 그 시각이다
     */
    public void establish(
            Member member,
            Instant authenticatedAt,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        CustomUserDetails userDetails = new CustomUserDetails(member);
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        userDetails, null, userDetails.getAuthorities());

        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(authentication);
        SecurityContextHolder.setContext(securityContext);

        HttpSession session = httpRequest.getSession(true);
        httpRequest.changeSessionId();
        securityContextRepository.saveContext(securityContext, httpRequest, httpResponse);
        session.setMaxInactiveInterval(DEFAULT_SESSION_TIMEOUT_SECONDS);
        RecentAuthentication.mark(session, authenticatedAt);
        memberSessionRegistry.register(userDetails.getPublicId(), session);
        // 인증과 등록 사이의 정지를 잡는다. 이유는 AuthService.ensureStillActive 참고.
        try {
            authService.ensureStillActive(userDetails.getPublicId());
        } catch (CustomException exception) {
            memberSessionRegistry.invalidateAll(userDetails.getPublicId());
            throw exception;
        }
        // 세션이 사라져도 30일 동안 다시 로그인하지 않게 로그인 유지 쿠키를 내려준다.
        rememberMeServices.loginSuccess(httpRequest, httpResponse, authentication);
        // IKA-134 세션과 함께 액세스, 리프레시 쿠키를 내려준다. 플래그가 꺼져 있으면 아무것도 하지 않는다.
        tokenCookieIssuer.issueOnLogin(httpRequest, httpResponse, member, authenticatedAt);
    }
}
