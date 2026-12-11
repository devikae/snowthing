package com.ikae.snowthing.domain.auth.controller;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.ikae.snowthing.domain.auth.dto.SocialLinkStartRequest;
import com.ikae.snowthing.domain.auth.dto.SocialSignUpRequest;
import com.ikae.snowthing.domain.auth.oauth2.OAuth2ExternalClient;
import com.ikae.snowthing.domain.auth.oauth2.OAuth2Properties;
import com.ikae.snowthing.domain.auth.oauth2.OAuthAuthorizationState;
import com.ikae.snowthing.domain.auth.oauth2.OAuthStateCookie;
import com.ikae.snowthing.domain.auth.oauth2.OAuthUserProfile;
import com.ikae.snowthing.domain.auth.oauth2.PendingSocialSignUp;
import com.ikae.snowthing.domain.auth.oauth2.PendingSocialSignUpStore;
import com.ikae.snowthing.domain.auth.service.AuthService;
import com.ikae.snowthing.domain.auth.service.OAuthAuthorizationIpRateLimiter;
import com.ikae.snowthing.domain.auth.service.SocialAuthService;
import com.ikae.snowthing.domain.auth.service.SocialLinkReauthService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.SocialProvider;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.AccountSuspendedException;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.BotDelegatedUserDetails;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.MemberSessionRegistry;
import com.ikae.snowthing.global.security.RecentAuthentication;
import com.ikae.snowthing.global.security.SnowthingRememberMeServices;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/auth/oauth2")
@RequiredArgsConstructor
public class OAuth2AuthController {

    static final String PROFILE_PATH = "/profile";
    private static final Duration STATE_TTL = Duration.ofMinutes(10);
    private static final int DEFAULT_SESSION_TIMEOUT_SECONDS =
            (int) Duration.ofHours(1).toSeconds();
    private static final int STATE_BYTES_LENGTH = 32;
    private static final int MAX_PENDING_AUTHORIZATIONS = 5;
    // IKA-138 state를 쿠키에 담으므로 길이를 UTF-8 바이트로 묶는다(한글은 글자당 3바이트). 5개가 모두 최대 길이여도 쿠키가 4KB 아래(약 2.2KB)에
    // 남는다.
    // 더 길면 브라우저가 쿠키를 조용히 버려 콜백이 state 오류로 실패한다. 넘으면 기본 경로로 보낸다.
    static final int MAX_RETURN_URL_BYTES = 256;

    private final OAuth2ExternalClient oauth2ExternalClient;
    private final SocialAuthService socialAuthService;
    private final AuthService authService;
    private final OAuth2Properties oauth2Properties;
    private final SecurityContextRepository securityContextRepository;
    private final MemberSessionRegistry memberSessionRegistry;
    private final OAuthAuthorizationIpRateLimiter authorizationIpRateLimiter;
    private final SocialLinkReauthService socialLinkReauthService;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final ClientIpResolver clientIpResolver;
    private final SnowthingRememberMeServices rememberMeServices;
    private final OAuthStateCookie oauthStateCookie;
    private final PendingSocialSignUpStore pendingSignUpStore;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @GetMapping("/authorize/{provider}")
    public ResponseEntity<Void> authorize(
            @PathVariable String provider,
            @RequestParam(required = false) String returnUrl,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        try {
            SocialProvider socialProvider = SocialProvider.from(provider);
            authorizationIpRateLimiter.check(clientIpResolver.resolve(httpRequest));
            String state = generateStateToken();
            String safeReturnUrl = sanitizeReturnUrl(returnUrl);
            URI authorizationUri =
                    oauth2ExternalClient.buildAuthorizationUri(socialProvider, state);

            addPendingAuthorization(
                    httpRequest,
                    httpResponse,
                    new OAuthAuthorizationState(
                            socialProvider,
                            state,
                            safeReturnUrl,
                            Instant.now(clock).plus(STATE_TTL),
                            null));

            return ResponseEntity.status(HttpStatus.FOUND).location(authorizationUri).build();
        } catch (CustomException exception) {
            return redirectToLoginError(exception.getErrorCode());
        }
    }

    /**
     * 로그인한 회원이 다른 소셜 로그인을 연결할 때 쓴다. CSRF 토큰을 받는 POST로 시작하고, 이동할 주소만 돌려준다.
     *
     * <p>연결할 회원 id는 클라이언트 값이 아니라 지금 인증 정보에서 꺼내 state와 함께 서명한 쿠키에 둔다(IKA-138). 서명이 있어 바꿔치기할 수 없다.
     *
     * <p>시작 전에 본인을 다시 확인한다. 비밀번호가 있으면 현재 비밀번호를, 소셜 전용이면 최근 10분 안의 로그인을 요구한다.
     */
    @PostMapping("/link/{provider}")
    public ResponseEntity<SocialLinkStartResponse> startLink(
            @PathVariable String provider,
            @Valid @RequestBody(required = false) SocialLinkStartRequest request,
            @AuthenticationPrincipal CustomUserDetails user,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        Long memberId = requireSessionMemberId(user);
        SocialProvider socialProvider = SocialProvider.from(provider);
        String clientIp = clientIpResolver.resolve(httpRequest);
        authorizationIpRateLimiter.check(clientIp);
        socialAuthService.requireProviderNotLinked(memberId, socialProvider);
        socialLinkReauthService.confirm(
                memberId,
                request == null ? null : request.currentPassword(),
                httpRequest,
                clientIp);
        String state = generateStateToken();
        URI authorizationUri = oauth2ExternalClient.buildAuthorizationUri(socialProvider, state);

        addPendingAuthorization(
                httpRequest,
                httpResponse,
                new OAuthAuthorizationState(
                        socialProvider,
                        state,
                        PROFILE_PATH,
                        Instant.now(clock).plus(STATE_TTL),
                        memberId));
        return ResponseEntity.ok(new SocialLinkStartResponse(authorizationUri.toString()));
    }

    @GetMapping("/callback/{provider}")
    public ResponseEntity<Void> callback(
            @PathVariable String provider,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        try {
            SocialProvider socialProvider = SocialProvider.from(provider);
            OAuthAuthorizationState savedState =
                    consumeAndValidateState(httpRequest, httpResponse, socialProvider, state);
            if (savedState.linkMemberId() != null) {
                return completeLink(socialProvider, savedState, code, state, error);
            }

            if (error != null && !error.isBlank()) {
                return redirectToLoginError(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
            }

            OAuthUserProfile profile =
                    oauth2ExternalClient.fetchUserProfile(socialProvider, code, state);
            Optional<Member> member = socialAuthService.findMemberForLogin(profile);
            if (member.isEmpty()) {
                pendingSignUpStore.save(httpResponse, profile, savedState.returnUrl());
                return redirectToFrontend("/signup/social");
            }

            establishAuthenticatedSession(member.get(), httpRequest, httpResponse);
            return redirectToFrontend(savedState.returnUrl());
        } catch (AccountSuspendedException exception) {
            // 소셜 인증을 마친 본인에게만 오는 경로라 풀리는 시각을 함께 넘긴다 (IKA-115).
            return redirectToLoginError(exception.getErrorCode(), exception.getSuspendedUntil());
        } catch (CustomException exception) {
            return redirectToLoginError(exception.getErrorCode());
        }
    }

    private ResponseEntity<Void> completeLink(
            SocialProvider provider,
            OAuthAuthorizationState savedState,
            String code,
            String state,
            String error) {
        try {
            if (error != null && !error.isBlank()) {
                throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
            }
            // 시작한 뒤 로그아웃하고 다른 계정으로 로그인했다면 세션 속성은 남아 있어도 회원이 바뀐다.
            Long sessionMemberId = currentSessionMemberId();
            if (!savedState.linkMemberId().equals(sessionMemberId)) {
                throw new CustomException(ErrorCode.SOCIAL_LINK_SESSION_MISMATCH);
            }
            OAuthUserProfile profile = oauth2ExternalClient.fetchUserProfile(provider, code, state);
            socialAuthService.linkSocialAccount(sessionMemberId, profile);
            return redirectToProfile("socialLinked", provider.name());
        } catch (CustomException exception) {
            return redirectToProfile("socialLinkError", exception.getErrorCode().name());
        }
    }

    private Long requireSessionMemberId(CustomUserDetails user) {
        if (user == null || user instanceof BotDelegatedUserDetails || user.getMemberId() == null) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        return user.getMemberId();
    }

    private Long currentSessionMemberId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof CustomUserDetails user
                && !(user instanceof BotDelegatedUserDetails)) {
            return user.getMemberId();
        }
        return null;
    }

    private ResponseEntity<Void> redirectToProfile(String parameter, String value) {
        URI uri =
                UriComponentsBuilder.fromUriString(
                                oauth2Properties.effectiveFrontendBaseUrl() + PROFILE_PATH)
                        .queryParam(parameter, value)
                        .encode()
                        .build()
                        .toUri();
        return ResponseEntity.status(HttpStatus.FOUND).location(uri).build();
    }

    @GetMapping("/signup/pending")
    public ResponseEntity<PendingSocialSignUpResponse> pendingSignUp(
            HttpServletRequest httpRequest) {
        PendingSocialSignUp pending =
                pendingSignUpStore
                        .peek(httpRequest)
                        .orElseThrow(() -> new CustomException(ErrorCode.OAUTH_SIGNUP_EXPIRED));
        return ResponseEntity.ok(new PendingSocialSignUpResponse(pending.provider()));
    }

    @PostMapping("/signup")
    public ResponseEntity<SocialSignUpResponse> completeSignUp(
            @Valid @RequestBody SocialSignUpRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        // 한 번만 꺼낸다(GETDEL). 같은 대기 정보로 두 번 가입할 수 없다.
        PendingSocialSignUpStore.Consumed consumed =
                pendingSignUpStore
                        .consume(httpRequest)
                        .orElseThrow(() -> new CustomException(ErrorCode.OAUTH_SIGNUP_EXPIRED));
        Member member;
        try {
            member = socialAuthService.completeSignUp(consumed.pending().toProfile(), request);
        } catch (RuntimeException exception) {
            // 닉네임 중복 같은 검증 실패면 남은 시간만큼 되돌려 놓아 처음부터 다시 하지 않게 한다.
            pendingSignUpStore.restore(consumed);
            throw exception;
        }
        pendingSignUpStore.clearCookie(httpResponse);
        establishAuthenticatedSession(member, httpRequest, httpResponse);
        return ResponseEntity.ok(new SocialSignUpResponse(consumed.pending().returnUrl()));
    }

    private ResponseEntity<Void> redirectToFrontend(String path) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(oauth2Properties.effectiveFrontendBaseUrl() + path))
                .build();
    }

    private OAuthAuthorizationState consumeAndValidateState(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse,
            SocialProvider provider,
            String requestState) {
        // 서명이 틀리거나 만료된 state는 읽을 때 빠진다.
        List<OAuthAuthorizationState> savedStates = oauthStateCookie.read(httpRequest);
        if (savedStates.isEmpty()) {
            throw new CustomException(ErrorCode.OAUTH_STATE_INVALID);
        }

        OAuthAuthorizationState matchedState = null;
        List<OAuthAuthorizationState> remainingStates = new ArrayList<>();
        for (OAuthAuthorizationState candidate : savedStates) {
            boolean matches = constantTimeEquals(candidate.state(), requestState);
            if (matches && candidate.provider() == provider && matchedState == null) {
                matchedState = candidate;
            } else {
                remainingStates.add(candidate);
            }
        }
        // 쓴 state를 뺀 목록을 다시 내려 같은 state를 두 번 쓰지 못하게 한다.
        oauthStateCookie.write(httpResponse, remainingStates);

        if (matchedState == null) {
            throw new CustomException(ErrorCode.OAUTH_STATE_INVALID);
        }
        return matchedState;
    }

    private void addPendingAuthorization(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse,
            OAuthAuthorizationState authorization) {
        List<OAuthAuthorizationState> pending = new ArrayList<>(oauthStateCookie.read(httpRequest));
        int overflow = pending.size() - MAX_PENDING_AUTHORIZATIONS + 1;
        if (overflow > 0) {
            pending.subList(0, overflow).clear();
        }
        pending.add(authorization);
        oauthStateCookie.write(httpResponse, pending);
    }

    private boolean constantTimeEquals(String savedState, String requestState) {
        if (requestState == null || requestState.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                savedState.getBytes(StandardCharsets.UTF_8),
                requestState.getBytes(StandardCharsets.UTF_8));
    }

    private void establishAuthenticatedSession(
            Member member, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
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
        Instant authenticatedAt = Instant.now(clock);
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

    private ResponseEntity<Void> redirectToLoginError(ErrorCode errorCode) {
        return redirectToLoginError(errorCode, null);
    }

    private ResponseEntity<Void> redirectToLoginError(
            ErrorCode errorCode, LocalDateTime suspendedUntil) {
        UriComponentsBuilder builder =
                UriComponentsBuilder.fromUriString(
                                oauth2Properties.effectiveFrontendBaseUrl() + "/login")
                        .queryParam("error", errorCode.name());
        if (suspendedUntil != null) {
            builder.queryParam("until", suspendedUntil.truncatedTo(ChronoUnit.MINUTES).toString());
        }
        URI loginErrorUri = builder.encode().build().toUri();
        return ResponseEntity.status(HttpStatus.FOUND).location(loginErrorUri).build();
    }

    private String generateStateToken() {
        byte[] bytes = new byte[STATE_BYTES_LENGTH];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sanitizeReturnUrl(String returnUrl) {
        if (returnUrl == null || returnUrl.isBlank()) {
            return "/";
        }
        String trimmed = returnUrl.trim();
        if (trimmed.getBytes(StandardCharsets.UTF_8).length > MAX_RETURN_URL_BYTES
                || !trimmed.startsWith("/")
                || trimmed.startsWith("//")
                || trimmed.contains("\\")
                || trimmed.contains("\r")
                || trimmed.contains("\n")) {
            return "/";
        }
        try {
            new URI(trimmed);
        } catch (URISyntaxException exception) {
            return "/";
        }
        return trimmed;
    }

    public record PendingSocialSignUpResponse(SocialProvider provider) {}

    public record SocialSignUpResponse(String returnUrl) {}

    public record SocialLinkStartResponse(String authorizationUrl) {}
}
