package com.ikae.snowthing.domain.auth.controller;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.auth.app.AppRequestLimiter;
import com.ikae.snowthing.domain.auth.app.AppTokenService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.RecentAuthentication;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;
import com.ikae.snowthing.global.web.ClientIpResolver;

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

    /** 앱 웹뷰가 User-Agent 끝에 붙이는 표시(IKA-145 약속). */
    static final String APP_USER_AGENT_MARK = "SnowThingApp/";

    private final AppTokenService appTokenService;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final AppRequestLimiter requestLimiter;
    private final ClientIpResolver clientIpResolver;

    /** 소셜 로그인 뒤 딥링크로 받은 1회용 코드를 토큰으로 바꾼다. */
    @PostMapping("/exchange")
    public ResponseEntity<AppTokenResponse> exchange(
            @RequestBody CodeRequest request, HttpServletRequest httpRequest) {
        requestLimiter.check(clientIpResolver.resolve(httpRequest), null);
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
        // 앱 웹뷰에서만 받는다. 일반 브라우저의 XSS가 이 경로로 몸통에 담긴 리프레시까지 얻는 길을 줄인다(UA는 우회할 수 있어 완전한 차단은 아니다).
        if (!isAppWebView(httpRequest)) {
            throw new CustomException(ErrorCode.APP_WEBVIEW_REQUIRED);
        }
        requestLimiter.check(clientIpResolver.resolve(httpRequest), user.getPublicId());
        // IKA-139 웹 로그인은 액세스 토큰 쿠키뿐이다. 토큰 필터가 auth_time을 남기지 않은 인증이면 확인할 로그인 묶음이 없어
        // 거부한다(fail-closed).
        Instant authTime =
                RecentAuthentication.authenticatedAt(httpRequest)
                        .orElseThrow(() -> new CustomException(ErrorCode.LOGIN_REQUIRED));
        // 그 로그인 묶음이 로그아웃되지 않았는지 본다.
        appTokenService.requireLiveFamily(
                tokenCookieIssuer.readSessionId(httpRequest).orElse(""), user.getPublicId());
        return noStore(
                new CodeResponse(
                        appTokenService.issueExchangeCode(
                                user.getMember(),
                                authTime,
                                request == null ? null : request.codeChallenge())));
    }

    /** 리프레시를 회전한다. 회전 응답을 잃은 재시도(60초 안)에도 새 리프레시를 준다. */
    @PostMapping("/refresh")
    public ResponseEntity<AppTokenResponse> refresh(
            @RequestBody RefreshRequest request, HttpServletRequest httpRequest) {
        requestLimiter.check(clientIpResolver.resolve(httpRequest), null);
        return noStore(AppTokenResponse.from(appTokenService.refresh(request.refreshToken())));
    }

    /** 이 기기의 리프레시와 거기 매달린 웹뷰 로그인을 지운다. 토큰이 틀려도 204다. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestBody AccessTokenRequest request, HttpServletRequest httpRequest) {
        requestLimiter.check(clientIpResolver.resolve(httpRequest), null);
        appTokenService.logout(request.accessToken());
        return ResponseEntity.noContent().build();
    }

    /**
     * 앱 웹뷰 안에서 부른다. 앱 액세스 토큰({@code Authorization: Bearer})으로 웹뷰 쿠키 저장소에 액세스, 리프레시 쿠키를 내린다(IKA-147
     * 브리지의 {@code session} 메시지).
     *
     * <ul>
     *   <li>앱 로그인으로 받은 family의 토큰만 받는다. 웹 쿠키로 받은 토큰, 로그아웃한 family의 토큰은 401이다.
     *   <li>웹뷰의 리프레시 family는 그 앱 family에 매달린다. 앱 로그아웃, 강제 로그아웃, 재사용 감지로 앱 family가 지워지면 웹뷰도 재발급이 막혀
     *       끊긴다(남은 액세스 토큰 15분 안). 앱 family 하나에 웹뷰 family는 하나뿐이라 다시 불러도 쌓이지 않는다.
     *   <li>세션과 로그인 유지 쿠키는 만들지 않는다. 앱과 따로 30일 살아남는 로그인을 남기지 않기 위해서다.
     * </ul>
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
        String accessToken = bearerToken(authorization);
        requestLimiter.check(clientIpResolver.resolve(httpRequest), null);
        AppTokenService.WebSessionGrant grant = appTokenService.webSessionGrant(accessToken);
        requestLimiter.check(null, grant.member().getPublicId());
        try {
            tokenCookieIssuer.issueWebviewCookies(
                    httpResponse, grant.member(), grant.authTime(), grant.appFamilyId());
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * 앱이 웹뷰 밖에서 그리는 내 정보 카드용 프로필. 앱 액세스 토큰({@code Authorization: Bearer})만 받고 닉네임과 프로필 사진만 준다. 검증
     * 규칙은 웹뷰 로그인과 같다(앱 family만, 로그아웃 뒤 거절, 만료면 {@code TOKEN_EXPIRED}).
     */
    @GetMapping("/me")
    public ResponseEntity<AppProfileResponse> me(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                    String authorization,
            HttpServletRequest httpRequest) {
        requestLimiter.check(clientIpResolver.resolve(httpRequest), null);
        Member member = appTokenService.appMember(bearerToken(authorization));
        return noStore(new AppProfileResponse(member.getNickname(), member.getProfileImageUrl()));
    }

    private static String bearerToken(String authorization) {
        return authorization != null && authorization.startsWith(BEARER_PREFIX)
                ? authorization.substring(BEARER_PREFIX.length()).trim()
                : null;
    }

    private static boolean isAppWebView(HttpServletRequest request) {
        String userAgent = request.getHeader(HttpHeaders.USER_AGENT);
        return userAgent != null && userAgent.contains(APP_USER_AGENT_MARK);
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record CodeRequest(String code, String codeVerifier) {}

    public record CodeChallengeRequest(String codeChallenge) {}

    public record CodeResponse(String code) {}

    public record RefreshRequest(String refreshToken) {}

    public record AccessTokenRequest(String accessToken) {}

    public record AppProfileResponse(String nickname, String profileImageUrl) {}

    /**
     * @param accessTokenExpiresIn 초
     * @param refreshTokenExpiresIn 초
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
