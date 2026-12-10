package com.ikae.snowthing.domain.auth.controller;

import java.time.Clock;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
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
import com.ikae.snowthing.global.security.token.MemberAuthRevoker;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;
import com.ikae.snowthing.global.security.token.TokenRefreshService;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final AuthService authService;
    private final MemberAuthRevoker memberAuthRevoker;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final ClientIpResolver clientIpResolver;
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

        Authentication authenticationToken =
                new UsernamePasswordAuthenticationToken(
                        loginRequest.getEmail(), loginRequest.getPassword());
        Authentication authentication = authenticationManager.authenticate(authenticationToken);
        loginAttemptLimiter.succeeded(loginRequest.getEmail(), clientIp);

        // IKA-139 세션을 만들지 않는다. 액세스, 리프레시 쿠키만 내려준다.
        CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
        tokenCookieIssuer.issueOnLogin(
                httpRequest, httpResponse, userDetails.getMember(), Instant.now(clock));
        // 인증과 발급 사이에 정지가 끼면 방금 만든 토큰을 지운다. 이유는 AuthService.ensureStillActive 참고.
        try {
            authService.ensureStillActive(userDetails.getPublicId());
        } catch (CustomException exception) {
            memberAuthRevoker.revokeAll(userDetails.getPublicId());
            tokenCookieIssuer.clearCookies(httpResponse);
            throw exception;
        }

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
