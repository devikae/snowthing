package com.ikae.snowthing.domain.auth.controller;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.auth.app.AppTokenService;
import com.ikae.snowthing.domain.auth.service.WebLoginSession;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.RecentAuthentication;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;

import lombok.RequiredArgsConstructor;

/**
 * 앱 로그인 API(IKA-148). 앱은 쿠키 대신 토큰 값을 JSON 몸통으로 주고받는다.
 *
 * <p>{@code /code}를 뺀 POST는 CSRF 검사를 건너뛴다(SecurityConfig). 교환, 재발급, 로그아웃은 쿠키로 인증하지 않고 응답도 쿠키를 만들지
 * 않아 다른 사이트가 피해자 브라우저로 보내도 얻는 것이 없다. 쿠키를 만드는 웹뷰 로그인은 Authorization 헤더가 있어야 해 CORS 사전 요청에 막힌다.
 */
@RestController
@RequestMapping("/api/v1/auth/app")
@RequiredArgsConstructor
public class AppAuthController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AppTokenService appTokenService;
    private final WebLoginSession webLoginSession;
    private final TokenCookieIssuer tokenCookieIssuer;

    /** 소셜 로그인 뒤 딥링크로 받은 1회용 코드를 토큰으로 바꾼다. */
    @PostMapping("/exchange")
    public ResponseEntity<AppTokenResponse> exchange(@RequestBody CodeRequest request) {
        return noStore(
                AppTokenResponse.from(
                        appTokenService.exchange(request.code(), request.codeVerifier())));
    }

    /**
     * 웹뷰에서 로그인한 회원(이메일 로그인)이 앱 토큰을 받을 1회용 코드를 만든다. 웹 로그인 쿠키로 인증하고 CSRF 토큰을 요구한다. 웹은 받은 코드를 브리지
     * {@code app-login}으로 앱에 넘기고, 앱은 {@code /exchange}로 토큰을 받는다.
     */
    @PostMapping("/code")
    public ResponseEntity<CodeResponse> issueCode(
            @RequestBody(required = false) CodeChallengeRequest request,
            @AuthenticationPrincipal CustomUserDetails user,
            HttpServletRequest httpRequest) {
        // 봇 위임과 API 토큰 주체는 회원 본인의 로그인이 아니다.
        if (user == null || user.getClass() != CustomUserDetails.class) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        // 액세스 토큰 쿠키로 인증된 요청이면(토큰 필터가 auth_time을 남김) 그 로그인 묶음이 로그아웃되지 않았는지 본다.
        if (httpRequest.getAttribute(RecentAuthentication.TOKEN_AUTH_TIME_ATTRIBUTE) != null) {
            appTokenService.requireLiveFamily(
                    tokenCookieIssuer.readSessionId(httpRequest).orElse(""), user.getPublicId());
        }
        Instant authTime = RecentAuthentication.authenticatedAt(httpRequest).orElse(Instant.EPOCH);
        return noStore(
                new CodeResponse(
                        appTokenService.issueExchangeCode(
                                user.getMember(),
                                authTime,
                                request == null ? null : request.codeChallenge())));
    }

    /** 리프레시를 회전한다. 회전 응답을 잃은 재시도(60초 안)에도 새 리프레시를 준다. */
    @PostMapping("/refresh")
    public ResponseEntity<AppTokenResponse> refresh(@RequestBody RefreshRequest request) {
        return noStore(AppTokenResponse.from(appTokenService.refresh(request.refreshToken())));
    }

    /** 이 기기의 리프레시를 지운다. 토큰이 틀려도 204다. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestBody AccessTokenRequest request) {
        appTokenService.logout(request.accessToken());
        return ResponseEntity.noContent().build();
    }

    /**
     * 앱 웹뷰 안에서 부른다. 앱 액세스 토큰({@code Authorization: Bearer})으로 웹 로그인과 같은 세션, 로그인 유지, 토큰 쿠키를 내려 웹뷰 쿠키
     * 저장소에 남긴다(IKA-147 브리지의 {@code session} 메시지).
     *
     * <p>CSRF 검사는 건너뛰지만 로그인 CSRF(공격자 계정으로 피해자를 로그인시키기)는 되지 않는다. Authorization 헤더는 단순 요청이 아니라 다른
     * 출처에서 보내려면 CORS 사전 요청이 필요하고, CORS는 눈팅 출처만 허용한다.
     */
    @PostMapping("/web-session")
    public ResponseEntity<Void> createWebSession(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                    String authorization,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String accessToken =
                authorization != null && authorization.startsWith(BEARER_PREFIX)
                        ? authorization.substring(BEARER_PREFIX.length()).trim()
                        : null;
        AppTokenService.WebSessionGrant grant = appTokenService.webSessionGrant(accessToken);
        webLoginSession.establish(grant.member(), grant.authTime(), httpRequest, httpResponse);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record CodeRequest(String code, String codeVerifier) {}

    public record CodeChallengeRequest(String codeChallenge) {}

    public record CodeResponse(String code) {}

    public record RefreshRequest(String refreshToken) {}

    public record AccessTokenRequest(String accessToken) {}

    /**
     * @param refreshToken 재발급 유예 응답이면 null. 앱은 가진 값을 그대로 쓴다
     * @param accessTokenExpiresIn 초
     * @param refreshTokenExpiresIn 초. refreshToken이 null이면 null
     */
    public record AppTokenResponse(
            String accessToken,
            long accessTokenExpiresIn,
            String refreshToken,
            Long refreshTokenExpiresIn) {

        static AppTokenResponse from(AppTokenService.AppTokens tokens) {
            Duration refreshTtl = tokens.refreshTtl();
            return new AppTokenResponse(
                    tokens.accessToken(),
                    tokens.accessTtl().toSeconds(),
                    tokens.refreshToken(),
                    refreshTtl == null ? null : refreshTtl.toSeconds());
        }
    }
}
