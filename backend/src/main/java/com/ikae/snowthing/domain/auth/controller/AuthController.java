package com.ikae.snowthing.domain.auth.controller;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.auth.dto.MemberLoginRequest;
import com.ikae.snowthing.domain.auth.dto.MemberLoginResponse;
import com.ikae.snowthing.domain.auth.service.AuthService;
import com.ikae.snowthing.domain.auth.service.LoginAttemptLimiter;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.MemberSessionRegistry;
import com.ikae.snowthing.global.security.RecentAuthentication;
import com.ikae.snowthing.global.security.SnowthingRememberMeServices;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;
import com.ikae.snowthing.global.security.token.TokenRefreshService;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final int DEFAULT_SESSION_TIMEOUT_SECONDS =
            (int) Duration.ofHours(1).toSeconds();

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final AuthService authService;
    private final MemberSessionRegistry memberSessionRegistry;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final ClientIpResolver clientIpResolver;
    private final SnowthingRememberMeServices rememberMeServices;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final TokenRefreshService tokenRefreshService;
    private final Clock clock;

    @PostMapping("/login")
    public ResponseEntity<MemberLoginResponse> login(
            @Valid @RequestBody MemberLoginRequest loginRequest,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        // 비밀번호를 검사하기 전에 시도 횟수를 먼저 쓴다. 차단 중이면 맞는 비밀번호도 여기서 429로 끝난다.
        String clientIp = clientIpResolver.resolve(httpRequest);
        loginAttemptLimiter.acquire(loginRequest.getEmail(), clientIp);

        // 1. Spring Security 표준 AuthenticationManager 위임 인증 처리
        Authentication authenticationToken =
                new UsernamePasswordAuthenticationToken(
                        loginRequest.getEmail(), loginRequest.getPassword());
        Authentication authentication = authenticationManager.authenticate(authenticationToken);
        loginAttemptLimiter.succeeded(loginRequest.getEmail(), clientIp);

        // 2. SecurityContext 생성 및 ContextHolder 설정
        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(authentication);
        SecurityContextHolder.setContext(securityContext);

        // 3. 세션 고정 공격 방어(Session Fixation Protection) 및 시큐리티 표준 SecurityContextRepository 저장
        HttpSession session = httpRequest.getSession(true);
        httpRequest.changeSessionId();
        securityContextRepository.saveContext(securityContext, httpRequest, httpResponse);

        // 4. 세션 타임아웃 적용
        // 30일 유지는 로그인 유지 쿠키가 맡는다. 서버 메모리 세션은 늘 1시간이다.
        session.setMaxInactiveInterval(DEFAULT_SESSION_TIMEOUT_SECONDS);
        Instant authenticatedAt = Instant.now(clock);
        RecentAuthentication.mark(session, authenticatedAt);

        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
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
        tokenCookieIssuer.issueOnLogin(
                httpRequest, httpResponse, userDetails.getMember(), authenticatedAt);

        MemberLoginResponse response = authService.getMemberProfileByEmail(loginRequest.getEmail());
        return ResponseEntity.ok(response);
    }

    /**
     * IKA-136 리프레시 쿠키로 액세스 토큰을 다시 받는다. 성공은 204와 새 쿠키, 실패는 401(다시 로그인) 또는 503(잠시 뒤 재시도). CSRF 검사를
     * 받는다. 플래그가 꺼져 있으면 없는 주소처럼 404다.
     */
    @PostMapping("/refresh")
    public ResponseEntity<Void> refresh(
            HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        if (!tokenCookieIssuer.isEnabled()) {
            return ResponseEntity.notFound().build();
        }
        tokenRefreshService.refresh(httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }
}
