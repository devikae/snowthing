package com.ikae.snowthing.global.security.token;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.global.security.RecentAuthentication;

import lombok.extern.slf4j.Slf4j;

/**
 * 액세스, 리프레시 쿠키를 내려주고 지운다(IKA-134, 설계 02_token.md 1장). 플래그가 꺼져 있으면 아무것도 하지 않는다.
 *
 * <ul>
 *   <li>두 쿠키 모두 HttpOnly, SameSite=Lax. Secure는 {@code snowthing.web.secure-cookies}를 따른다(로컬 http는
 *       끔).
 *   <li>액세스: Path=/, Max-Age는 리프레시와 같다(일반 30일, 관리자 8시간). JWT 자체 만료는 15분이다. 쿠키를 오래 두는 이유는 로그아웃이 만료된
 *       토큰에서도 sid를 읽어 family를 지우고, 프론트가 "로그인했을 수 있음"을 쿠키로 알게 하려는 것이다.
 *   <li>리프레시: Path를 재발급 주소로 좁혀 일반 요청에는 실리지 않는다.
 * </ul>
 *
 * <p>리프레시 저장(Redis)이 실패해도 로그인은 성공시킨다. 액세스 쿠키만 내려주고 WARN을 남긴다(02_token.md 11장).
 */
@Slf4j
@Component
public class TokenCookieIssuer {

    private final AccessTokenService accessTokenService;
    private final RefreshTokenStore refreshTokenStore;
    private final TokenAuthProperties properties;
    private final boolean secureCookies;

    public TokenCookieIssuer(
            AccessTokenService accessTokenService,
            RefreshTokenStore refreshTokenStore,
            TokenAuthProperties properties,
            @Value("${snowthing.web.secure-cookies:false}") boolean secureCookies) {
        this.accessTokenService = accessTokenService;
        this.refreshTokenStore = refreshTokenStore;
        this.properties = properties;
        this.secureCookies = secureCookies;
    }

    public boolean isEnabled() {
        return properties.enabled();
    }

    /** 비밀번호나 소셜 로그인 성공 직후. 세션 처리가 끝난 뒤 부른다. authTime은 이번 로그인 시각이다. */
    public void issueOnLogin(
            HttpServletRequest request,
            HttpServletResponse response,
            Member member,
            Instant authTime) {
        if (!properties.enabled()) {
            return;
        }
        issueTokens(response, member.getPublicId(), member.getId(), member.getRole(), authTime);
    }

    /**
     * 쿠키 없이 토큰 값을 돌려준다(IKA-148 앱 로그인). 앱은 리프레시 없이는 로그인을 이어갈 수 없으므로 웹과 달리 리프레시 저장이 실패하면 로그인도 실패시킨다.
     *
     * @throws IllegalStateException 토큰 인증이 꺼져 있을 때
     * @throws RuntimeException 리프레시 저장(Redis) 오류
     */
    public TokenPair issuePair(Member member, Instant authTime) {
        if (!properties.enabled()) {
            throw new IllegalStateException("토큰 인증이 꺼져 있다");
        }
        boolean admin = member.getRole() == Role.ROLE_ADMIN;
        String familyId = RefreshTokenStore.newFamilyId();
        RefreshTokenStore.IssuedRefreshToken refresh =
                refreshTokenStore.issue(
                        familyId,
                        member.getPublicId(),
                        admin,
                        authTime,
                        RefreshTokenStore.Client.APP,
                        null);
        String accessToken =
                accessTokenService.issue(member.getPublicId(), member.getId(), familyId, authTime);
        // 쿠키 보관 기간(관리자 8시간)이 아니라 family가 처음 실제로 살아 있는 시간(관리자는 유휴 60분)을 알려 준다.
        Duration usableTtl =
                admin
                        ? min(
                                properties.adminRefreshIdleTtl(),
                                properties.adminRefreshAbsoluteTtl())
                        : properties.refreshTokenTtl();
        return new TokenPair(accessToken, refresh.cookieValue(), usableTtl);
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /**
     * 앱 웹뷰에 로그인 쿠키(액세스, 리프레시)만 내린다(IKA-148). 세션과 로그인 유지 쿠키는 만들지 않는다. 리프레시 family는 앱 family에 매달린 웹뷰
     * family라 앱 로그아웃, 강제 로그아웃, 재사용 감지로 앱 family가 지워지면 함께 끊긴다. 같은 앱 family의 이전 웹뷰 family는 지운다.
     *
     * @throws RuntimeException 리프레시 저장(Redis) 오류. 웹뷰 로그인은 리프레시 없이 의미가 없어 실패시킨다
     */
    public void issueWebviewCookies(
            HttpServletResponse response, Member member, Instant authTime, String appFamilyId) {
        if (!properties.enabled()) {
            throw new IllegalStateException("토큰 인증이 꺼져 있다");
        }
        boolean admin = member.getRole() == Role.ROLE_ADMIN;
        String familyId = RefreshTokenStore.newFamilyId();
        RefreshTokenStore.IssuedRefreshToken refresh =
                refreshTokenStore.issue(
                        familyId,
                        member.getPublicId(),
                        admin,
                        authTime,
                        RefreshTokenStore.Client.WEBVIEW,
                        appFamilyId);
        response.addCookie(
                cookie(
                        properties.refreshCookieName(),
                        refresh.cookieValue(),
                        properties.refreshCookiePath(),
                        refresh.cookieMaxAge()));
        response.addCookie(
                cookie(
                        properties.accessCookieName(),
                        accessTokenService.issue(
                                member.getPublicId(), member.getId(), familyId, authTime),
                        "/",
                        refresh.cookieMaxAge()));
    }

    /**
     * @param refreshToken {@code {familyId}.{secret}}. 웹 리프레시 쿠키 값과 같은 형식이다
     * @param refreshTtl 리프레시 수명
     */
    public record TokenPair(String accessToken, String refreshToken, Duration refreshTtl) {}

    /**
     * 세션으로만 인증된 요청에 토큰을 붙인다(강제 로그아웃 없는 전환, 02_token.md 12장). 로그인 유지 쿠키로 다시 만든 세션처럼 로그인 시각 기록이 없으면
     * auth_time을 0(1970년)으로 둔다. 그래서 최근 로그인 확인이 늘 실패해 지금 세션 규칙("기록 없으면 오래된 로그인")과 같아진다.
     */
    public void upgradeSession(
            HttpServletRequest request,
            HttpServletResponse response,
            String publicId,
            Long memberId,
            Role role,
            HttpSession session) {
        if (!properties.enabled()) {
            return;
        }
        Instant authTime = RecentAuthentication.authenticatedAt(session).orElse(Instant.EPOCH);
        issueTokens(response, publicId, memberId, role, authTime);
    }

    /**
     * 로그아웃 때 두 쿠키를 지우고, 액세스 쿠키의 sid(만료됐어도 서명이 맞으면 읽는다)로 Redis family를 지운다. 리프레시 쿠키는 Path가 달라 로그아웃
     * 요청에 실리지 않으므로 sid로 찾는다. Redis 삭제가 실패해도 쿠키는 지운다. 그 family는 TTL까지 남지만 쿠키가 지워진 브라우저에서는 쓸 수 없다.
     */
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        if (!properties.enabled()) {
            return;
        }
        accessTokenService
                .readIgnoringExpiry(readAccessCookie(request))
                .map(AccessTokenClaims::sessionId)
                .ifPresent(
                        sid -> {
                            try {
                                refreshTokenStore.deleteFamily(sid);
                            } catch (RuntimeException exception) {
                                log.warn(
                                        "로그아웃 리프레시 삭제 실패: {}",
                                        exception.getClass().getSimpleName());
                            }
                        });
        clearCookies(response);
    }

    /** 두 토큰 쿠키를 지운다. 로그아웃과 재발급 거절(IKA-136)이 쓴다. */
    public void clearCookies(HttpServletResponse response) {
        response.addCookie(cookie(properties.accessCookieName(), "", "/", Duration.ZERO));
        response.addCookie(
                cookie(
                        properties.refreshCookieName(),
                        "",
                        properties.refreshCookiePath(),
                        Duration.ZERO));
    }

    /** 재발급(IKA-136)이 새 액세스 쿠키를 내린다. 수명은 family의 남은 수명이다. */
    public void writeAccessCookie(HttpServletResponse response, String token, Duration maxAge) {
        response.addCookie(cookie(properties.accessCookieName(), token, "/", maxAge));
    }

    /** 재발급(IKA-136)이 회전한 리프레시 쿠키를 내린다. */
    public void writeRefreshCookie(HttpServletResponse response, String value, Duration maxAge) {
        response.addCookie(
                cookie(
                        properties.refreshCookieName(),
                        value,
                        properties.refreshCookiePath(),
                        maxAge));
    }

    /** 액세스 쿠키의 sid(로그인 묶음 id). 만료됐어도 서명이 맞으면 읽는다. 로그아웃이 채팅 연결을 끊을 때 쓴다(IKA-138). */
    public java.util.Optional<String> readSessionId(HttpServletRequest request) {
        if (!properties.enabled()) {
            return java.util.Optional.empty();
        }
        return accessTokenService
                .readIgnoringExpiry(readAccessCookie(request))
                .map(AccessTokenClaims::sessionId);
    }

    /** 요청의 액세스 쿠키 값. 없으면 null. */
    public String readAccessCookie(HttpServletRequest request) {
        return readCookie(request, properties.accessCookieName());
    }

    /** 요청의 리프레시 쿠키 값. Path가 재발급 주소라 그 요청에만 실린다. 없으면 null. */
    public String readRefreshCookie(HttpServletRequest request) {
        return readCookie(request, properties.refreshCookieName());
    }

    private static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void issueTokens(
            HttpServletResponse response,
            String publicId,
            Long memberId,
            Role role,
            Instant authTime) {
        boolean admin = role == Role.ROLE_ADMIN;
        String familyId = RefreshTokenStore.newFamilyId();
        try {
            RefreshTokenStore.IssuedRefreshToken refresh =
                    refreshTokenStore.issue(familyId, publicId, admin, authTime);
            response.addCookie(
                    cookie(
                            properties.refreshCookieName(),
                            refresh.cookieValue(),
                            properties.refreshCookiePath(),
                            refresh.cookieMaxAge()));
        } catch (RuntimeException exception) {
            log.warn(
                    "리프레시 토큰 저장 실패, 액세스 쿠키만 발급 member={} error={}",
                    publicId,
                    exception.getClass().getSimpleName());
        }
        String accessToken = accessTokenService.issue(publicId, memberId, familyId, authTime);
        response.addCookie(
                cookie(
                        properties.accessCookieName(),
                        accessToken,
                        "/",
                        refreshTokenStore.cookieMaxAge(admin)));
    }

    private Cookie cookie(String name, String value, String path, Duration maxAge) {
        Cookie cookie = new Cookie(name, value);
        cookie.setHttpOnly(true);
        cookie.setSecure(secureCookies);
        cookie.setPath(path);
        cookie.setMaxAge((int) maxAge.toSeconds());
        cookie.setAttribute("SameSite", "Lax");
        return cookie;
    }
}
