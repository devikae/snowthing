package com.ikae.snowthing.domain.auth.app;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.token.AccessTokenClaims;
import com.ikae.snowthing.global.security.token.AccessTokenService;
import com.ikae.snowthing.global.security.token.RefreshTokenStore;
import com.ikae.snowthing.global.security.token.TokenAuthProperties;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;
import com.ikae.snowthing.global.security.token.TokenRefreshService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 앱 로그인(IKA-148). 앱은 쿠키 대신 토큰 값을 몸통으로 주고받는다. 토큰 형식, 저장, 회전 규칙은 웹(IKA-134, IKA-136)과 같다.
 *
 * <ol>
 *   <li>소셜 로그인을 마친 시스템 브라우저가 {@code snowthing://auth/callback?code=...}로 돌아온다. 코드는 1회용, 60초다.
 *   <li>앱이 {@link #exchange}로 코드를 액세스, 리프레시 토큰으로 바꾼다.
 *   <li>앱이 웹뷰에 액세스 토큰을 넘기면 웹뷰가 {@code POST /api/v1/auth/app/web-session}(Bearer)으로 웹 로그인 쿠키를
 *       받는다({@link #webSessionGrant}).
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppTokenService {

    private final AppLoginCodeStore codeStore;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final TokenRefreshService tokenRefreshService;
    private final AccessTokenService accessTokenService;
    private final RefreshTokenStore refreshTokenStore;
    private final TokenAuthProperties tokenProperties;
    private final MemberRepository memberRepository;
    private final Clock clock;

    public boolean isAvailable() {
        return tokenCookieIssuer.isEnabled();
    }

    /** 소셜 로그인을 방금 마친 회원에게 토큰 교환 코드를 만든다. */
    public String issueExchangeCode(Member member, String codeChallenge) {
        return issueExchangeCode(member, Instant.now(clock), codeChallenge);
    }

    /**
     * 웹뷰에서 이미 로그인한 회원(이메일 로그인)에게 토큰 교환 코드를 만든다.
     *
     * @param authTime 웹 로그인 시각. 앱 토큰의 auth_time으로 이어진다
     */
    public String issueExchangeCode(Member member, Instant authTime, String codeChallenge) {
        requireAvailable();
        if (!Pkce.isValidChallenge(codeChallenge)) {
            throw new CustomException(ErrorCode.APP_PKCE_REQUIRED);
        }
        requireActive(member);
        return codeStore.issue(member.getPublicId(), authTime, codeChallenge);
    }

    /** 코드를 먼저 꺼내(지워) verifier가 틀려도 같은 코드로 다시 시도할 수 없게 한다. */
    public AppTokens exchange(String code, String codeVerifier) {
        requireAvailable();
        AppLoginCodeStore.Entry entry =
                codeStore
                        .consume(code)
                        .orElseThrow(() -> new CustomException(ErrorCode.APP_LOGIN_CODE_INVALID));
        if (!Pkce.matches(codeVerifier, entry.codeChallenge())) {
            throw new CustomException(ErrorCode.APP_PKCE_INVALID);
        }
        return issueTokens(activeMember(entry.publicId()), entry.authTime());
    }

    /** 이미 본인 확인을 마친 회원(Apple 네이티브 로그인, IKA-150)에게 앱 토큰을 바로 준다. */
    public AppTokens issueTokens(Member member, Instant authTime) {
        requireAvailable();
        requireActive(member);
        TokenCookieIssuer.TokenPair pair;
        try {
            pair = tokenCookieIssuer.issuePair(member, authTime);
        } catch (RuntimeException exception) {
            log.warn("앱 토큰 발급 실패: {}", exception.getClass().getSimpleName());
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        return new AppTokens(
                pair.accessToken(),
                tokenProperties.accessTokenTtl(),
                pair.refreshToken(),
                pair.refreshTtl());
    }

    /** 리프레시를 회전한다. 직전 값이 60초 안에 다시 오면(회전 응답을 잃은 재시도) 다시 회전해 새 리프레시를 준다. */
    public AppTokens refresh(String refreshToken) {
        requireAvailable();
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        // 앱은 한 기기 하나의 클라이언트라, 회전 응답을 잃은 재시도(유예 안)에도 새 리프레시를 준다.
        TokenRefreshService.Refreshed refreshed = tokenRefreshService.rotate(refreshToken, true);
        return new AppTokens(
                refreshed.accessToken(),
                tokenProperties.accessTokenTtl(),
                refreshed.refreshToken(),
                refreshed.refreshToken() == null ? null : refreshed.remaining());
    }

    /**
     * 액세스 토큰의 sid로 이 기기의 리프레시 family를 지운다. 거기 매달린 웹뷰 family도 함께 지워진다. 만료됐어도 서명이 맞으면 지운다(앱이 오래 꺼져 있다
     * 로그아웃해도 끊기게). 별도 인증 없이 받는 것은 의도다: 서명이 맞는 토큰을 가진 쪽이 할 수 있는 일은 그 로그인을 끊는 것뿐이다. 틀린 토큰은 조용히 넘긴다.
     */
    public void logout(String accessToken) {
        if (!isAvailable() || accessToken == null || accessToken.isBlank()) {
            return;
        }
        accessTokenService
                .readIgnoringExpiry(accessToken)
                .map(AccessTokenClaims::sessionId)
                .ifPresent(
                        sid -> {
                            try {
                                refreshTokenStore.deleteFamily(sid);
                            } catch (RuntimeException exception) {
                                log.warn(
                                        "앱 로그아웃 리프레시 삭제 실패: {}",
                                        exception.getClass().getSimpleName());
                            }
                        });
    }

    /**
     * 앱 액세스 토큰을 검증해 웹 로그인 쿠키를 만들 회원과 로그인 시각을 준다. auth_time은 앱 로그인 시각을 이어받아 웹뷰 로그인이 "최근 로그인"을 새로 만들지
     * 않는다. 서명은 맞고 만료만 됐으면 {@code TOKEN_EXPIRED}라 앱이 재발급 뒤 다시 부른다.
     */
    public WebSessionGrant webSessionGrant(String accessToken) {
        AppGrant grant = verifyAppToken(accessToken);
        return new WebSessionGrant(
                grant.member(), grant.claims().authTime(), grant.claims().sessionId());
    }

    /**
     * 앱 액세스 토큰의 회원을 준다. 앱이 웹뷰를 띄우지 않고 프로필을 그릴 때 쓴다({@code GET /api/v1/auth/app/me}). 검증 규칙은 {@link
     * #webSessionGrant}와 같다.
     */
    public Member appMember(String accessToken) {
        return verifyAppToken(accessToken).member();
    }

    /** 서명, 만료, 살아 있는 앱 family, 활성 회원을 모두 확인한다. 서명은 맞고 만료만 됐으면 {@code TOKEN_EXPIRED}다. */
    private AppGrant verifyAppToken(String accessToken) {
        requireAvailable();
        if (accessToken == null || accessToken.isBlank()) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        AccessTokenClaims claims =
                accessTokenService
                        .verify(accessToken)
                        .orElseThrow(
                                () ->
                                        new CustomException(
                                                accessTokenService
                                                                .readIgnoringExpiry(accessToken)
                                                                .isPresent()
                                                        ? ErrorCode.TOKEN_EXPIRED
                                                        : ErrorCode.LOGIN_REQUIRED));
        // 앱이 받은 family(앱 로그인)의 토큰만 받는다. 웹 쿠키로 받은 토큰이나 로그아웃으로 지운 family의 토큰(남은 15분)으로 새 로그인을
        // 만들어 수명을 늘리지 못하게 한다.
        RefreshTokenStore.FamilyInfo family = liveFamily(claims.sessionId(), claims.publicId());
        if (family.client() != RefreshTokenStore.Client.APP) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        return new AppGrant(claims, activeMember(claims.publicId()));
    }

    private record AppGrant(AccessTokenClaims claims, Member member) {}

    /**
     * 웹 로그인 쿠키로 앱 코드를 받을 때(/code) 쓴다. 액세스 토큰으로 인증된 요청이면 그 묶음이 살아 있어야 한다. 세션으로 인증된 요청은 로그아웃이 세션을
     * 지우므로 따로 확인하지 않는다(sessionId가 null).
     */
    public void requireLiveFamily(String sessionId, String publicId) {
        if (sessionId == null) {
            return;
        }
        liveFamily(sessionId, publicId);
    }

    private RefreshTokenStore.FamilyInfo liveFamily(String sessionId, String publicId) {
        Optional<RefreshTokenStore.FamilyInfo> family;
        try {
            family = refreshTokenStore.family(sessionId);
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        return family.filter(info -> info.publicId().equals(publicId))
                .orElseThrow(() -> new CustomException(ErrorCode.LOGIN_REQUIRED));
    }

    private void requireAvailable() {
        if (!isAvailable()) {
            throw new CustomException(ErrorCode.APP_LOGIN_UNAVAILABLE);
        }
    }

    private Member activeMember(String publicId) {
        Member member =
                memberRepository
                        .findByPublicId(publicId)
                        .orElseThrow(() -> new CustomException(ErrorCode.LOGIN_REQUIRED));
        requireActive(member);
        return member;
    }

    // 웹 토큰 필터와 같은 규칙: 정지, 탈퇴, 비활성 회원에게는 토큰을 주지 않는다.
    private static void requireActive(Member member) {
        CustomUserDetails userDetails = new CustomUserDetails(member);
        if (!userDetails.isEnabled() || !userDetails.isAccountNonLocked()) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
    }

    /**
     * @param refreshToken grace 재발급이면 null
     * @param refreshTtl refreshToken이 있을 때 그 수명
     */
    public record AppTokens(
            String accessToken, Duration accessTtl, String refreshToken, Duration refreshTtl) {}

    /**
     * @param appFamilyId 근거가 된 앱 family. 웹뷰 family를 여기에 매단다
     */
    public record WebSessionGrant(Member member, Instant authTime, String appFamilyId) {}
}
