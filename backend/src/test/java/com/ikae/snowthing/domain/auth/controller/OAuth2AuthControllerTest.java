package com.ikae.snowthing.domain.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.test.util.ReflectionTestUtils;

import com.ikae.snowthing.domain.auth.app.AppAuthProperties;
import com.ikae.snowthing.domain.auth.app.AppTokenService;
import com.ikae.snowthing.domain.auth.app.Pkce;
import com.ikae.snowthing.domain.auth.apple.AppleNameStash;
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
import com.ikae.snowthing.domain.auth.service.WebLoginSession;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.entity.SocialProvider;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.MemberSessionRegistry;
import com.ikae.snowthing.global.security.RecentAuthentication;
import com.ikae.snowthing.global.security.SnowthingRememberMeServices;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;
import com.ikae.snowthing.global.web.ClientIpResolver;

class OAuth2AuthControllerTest {

    private OAuth2ExternalClient oauth2ExternalClient;
    private SocialAuthService socialAuthService;
    private AuthService authService;
    private SecurityContextRepository securityContextRepository;
    private MemberSessionRegistry memberSessionRegistry;
    private OAuthAuthorizationIpRateLimiter authorizationIpRateLimiter;
    private SocialLinkReauthService socialLinkReauthService;
    private ClientIpResolver clientIpResolver;
    private SnowthingRememberMeServices rememberMeServices;
    private OAuthStateCookie stateCookie;
    private PendingSocialSignUpStore pendingStore;
    private AppTokenService appTokenService;
    private AppleNameStash appleNameStash;
    private OAuth2AuthController controller;

    @BeforeEach
    void setUp() {
        oauth2ExternalClient = mock(OAuth2ExternalClient.class);
        socialAuthService = mock(SocialAuthService.class);
        authService = mock(AuthService.class);
        securityContextRepository = mock(SecurityContextRepository.class);
        memberSessionRegistry = mock(MemberSessionRegistry.class);
        authorizationIpRateLimiter = mock(OAuthAuthorizationIpRateLimiter.class);
        socialLinkReauthService = mock(SocialLinkReauthService.class);
        clientIpResolver = mock(ClientIpResolver.class);
        rememberMeServices = mock(SnowthingRememberMeServices.class);
        given(clientIpResolver.resolve(any())).willReturn("203.0.113.10");

        OAuth2Properties oauth2Properties =
                new OAuth2Properties("https://snowthing.org", 3000, 5000, null, null, null);
        Clock fixedClock =
                Clock.fixed(Instant.parse("2026-10-19T05:00:00Z"), ZoneId.of("Asia/Seoul"));
        stateCookie =
                new OAuthStateCookie("oauth-state-test-key", "unused-fallback", false, fixedClock);
        pendingStore = mock(PendingSocialSignUpStore.class);
        appTokenService = mock(AppTokenService.class);
        appleNameStash = mock(AppleNameStash.class);
        given(appTokenService.isAvailable()).willReturn(true);

        controller =
                new OAuth2AuthController(
                        oauth2ExternalClient,
                        socialAuthService,
                        authService,
                        oauth2Properties,
                        authorizationIpRateLimiter,
                        socialLinkReauthService,
                        clientIpResolver,
                        stateCookie,
                        pendingStore,
                        new WebLoginSession(
                                securityContextRepository,
                                memberSessionRegistry,
                                authService,
                                rememberMeServices,
                                mock(TokenCookieIssuer.class)),
                        appTokenService,
                        new AppAuthProperties(
                                List.of(
                                        "snowthing://auth/callback",
                                        "exp://127.0.0.1:8081/--/auth/callback"),
                                java.time.Duration.ofSeconds(60)),
                        appleNameStash,
                        fixedClock);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static CustomUserDetails member(long id, String publicId) {
        Member member =
                Member.builder()
                        .publicId(publicId)
                        .email(publicId + "@snowthing.org")
                        .password("encoded")
                        .nickname(publicId)
                        .role(Role.ROLE_USER)
                        .status(MemberStatus.ACTIVE)
                        .build();
        ReflectionTestUtils.setField(member, "id", id);
        return new CustomUserDetails(member);
    }

    private static void loginAs(CustomUserDetails user) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        SecurityContextHolder.setContext(context);
    }

    /** 브라우저 쿠키 저장소 흉내. 응답의 state 쿠키를 다음 요청에 싣는다. */
    private static final class Jar {
        private Cookie stateCookie;

        MockHttpServletRequest request() {
            MockHttpServletRequest request = new MockHttpServletRequest();
            if (stateCookie != null) {
                request.setCookies(stateCookie);
            }
            return request;
        }

        void take(MockHttpServletResponse response) {
            Cookie cookie = response.getCookie(OAuthStateCookie.COOKIE_NAME);
            if (cookie != null) {
                stateCookie = cookie.getMaxAge() == 0 ? null : cookie;
            }
        }
    }

    private List<OAuthAuthorizationState> states(Jar jar) {
        return stateCookie.read(jar.request());
    }

    private ResponseEntity<Void> authorize(Jar jar, String provider, String returnUrl) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        ResponseEntity<Void> result =
                controller.authorize(
                        provider, returnUrl, null, null, null, null, jar.request(), response);
        jar.take(response);
        return result;
    }

    private ResponseEntity<Void> callback(
            Jar jar, String provider, String code, String state, MockHttpServletResponse response) {
        ResponseEntity<Void> result =
                controller.callback(provider, code, state, null, jar.request(), response);
        jar.take(response);
        return result;
    }

    private Jar startLink(CustomUserDetails user) {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.KAKAO), anyString()))
                .willReturn(URI.create("https://kauth.kakao.com/oauth/authorize"));
        Jar jar = new Jar();
        MockHttpServletRequest request = jar.request();
        MockHttpServletResponse response = new MockHttpServletResponse();
        var result =
                controller.startLink(
                        "kakao",
                        new SocialLinkStartRequest("current-password"),
                        user,
                        request,
                        response);
        assertThat(result.getBody().authorizationUrl())
                .isEqualTo("https://kauth.kakao.com/oauth/authorize");
        assertThat(request.getSession(false)).isNull();
        jar.take(response);
        return jar;
    }

    private ResponseEntity<Void> linkCallback(Jar jar, String state) {
        return callback(jar, "kakao", "code", state, new MockHttpServletResponse());
    }

    private static Member activeMember(String email, String nickname) {
        return Member.builder()
                .email(email)
                .nickname(nickname)
                .role(Role.ROLE_USER)
                .status(MemberStatus.ACTIVE)
                .build();
    }

    @Test
    @DisplayName("로그인한 회원이 연결을 마치면 지금 회원에게 붙이고 세션은 새로 만들지 않는다")
    void link_Success_AttachesToSessionMemberAndRedirectsToProfile() {
        CustomUserDetails user = member(7L, "member-7");
        Jar jar = startLink(user);
        OAuthAuthorizationState saved = states(jar).get(0);
        assertThat(saved.linkMemberId()).isEqualTo(7L);
        String state = saved.state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.KAKAO, "kakao-1", "k@kakao.com", true, "보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.KAKAO, "code", state))
                .willReturn(profile);
        loginAs(user);

        ResponseEntity<Void> response = linkCallback(jar, state);

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/profile?socialLinked=KAKAO"));
        verify(socialAuthService).linkSocialAccount(7L, profile);
        verify(socialAuthService, never()).findMemberForLogin(any());
        verify(securityContextRepository, never()).saveContext(any(), any(), any());
    }

    @Test
    @DisplayName("로그인하지 않은 사용자는 연결을 시작할 수 없다")
    void startLink_Unauthenticated_Rejected() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(
                        () ->
                                controller.startLink(
                                        "kakao",
                                        null,
                                        null,
                                        new MockHttpServletRequest(),
                                        response))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_REQUIRED);
        assertThat(response.getCookie(OAuthStateCookie.COOKIE_NAME)).isNull();
        verify(oauth2ExternalClient, never()).buildAuthorizationUri(any(), anyString());
    }

    @Test
    @DisplayName("이미 같은 제공자가 연결돼 있으면 소셜 로그인 화면으로 보내지 않는다")
    void startLink_ProviderAlreadyLinked_Rejected() {
        CustomUserDetails user = member(7L, "member-7");
        willThrow(new CustomException(ErrorCode.SOCIAL_PROVIDER_ALREADY_LINKED))
                .given(socialAuthService)
                .requireProviderNotLinked(7L, SocialProvider.KAKAO);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(
                        () ->
                                controller.startLink(
                                        "kakao",
                                        null,
                                        user,
                                        new MockHttpServletRequest(),
                                        response))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SOCIAL_PROVIDER_ALREADY_LINKED);
        assertThat(response.getCookie(OAuthStateCookie.COOKIE_NAME)).isNull();
    }

    @Test
    @DisplayName("연결을 시작하기 전에 받은 현재 비밀번호와 요청, IP로 본인을 다시 확인한다")
    void startLink_ConfirmsIdentityWithPasswordSessionAndIp() {
        CustomUserDetails user = member(7L, "member-7");

        startLink(user);

        verify(socialLinkReauthService)
                .confirm(eq(7L), eq("current-password"), any(), eq("203.0.113.10"));
    }

    @Test
    @DisplayName("다시 확인에 실패하면 state를 만들지 않고 소셜 로그인 화면으로 보내지 않는다")
    void startLink_ReauthFailed_DoesNotStartAuthorization() {
        CustomUserDetails user = member(7L, "member-7");
        willThrow(new CustomException(ErrorCode.CURRENT_PASSWORD_MISMATCH))
                .given(socialLinkReauthService)
                .confirm(eq(7L), any(), any(), anyString());
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(
                        () ->
                                controller.startLink(
                                        "kakao",
                                        new SocialLinkStartRequest("wrong"),
                                        user,
                                        new MockHttpServletRequest(),
                                        response))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CURRENT_PASSWORD_MISMATCH);
        assertThat(response.getCookie(OAuthStateCookie.COOKIE_NAME)).isNull();
        verify(oauth2ExternalClient, never()).buildAuthorizationUri(any(), anyString());
    }

    @Test
    @DisplayName("연결을 시작한 뒤 로그인한 회원이 바뀌면 토큰을 교환하지 않고 거부한다")
    void linkCallback_SessionMemberChanged_Rejected() {
        Jar jar = startLink(member(7L, "member-7"));
        String state = states(jar).get(0).state();
        loginAs(member(8L, "member-8"));

        ResponseEntity<Void> response = linkCallback(jar, state);

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(
                        URI.create(
                                "https://snowthing.org/profile?socialLinkError=SOCIAL_LINK_SESSION_MISMATCH"));
        verify(oauth2ExternalClient, never()).fetchUserProfile(any(), any(), any());
        verify(socialAuthService, never()).linkSocialAccount(any(), any());
    }

    @Test
    @DisplayName("연결 도중 로그아웃해 인증 정보가 없으면 거부한다")
    void linkCallback_LoggedOut_Rejected() {
        Jar jar = startLink(member(7L, "member-7"));
        String state = states(jar).get(0).state();

        ResponseEntity<Void> response = linkCallback(jar, state);

        assertThat(response.getHeaders().getLocation().toString())
                .endsWith("socialLinkError=SOCIAL_LINK_SESSION_MISMATCH");
        verify(socialAuthService, never()).linkSocialAccount(any(), any());
    }

    @Test
    @DisplayName("다른 눈팅 계정이 쓰는 소셜 계정이면 내 정보 화면에 이유를 전한다")
    void linkCallback_AccountInUse_RedirectsWithError() {
        CustomUserDetails user = member(7L, "member-7");
        Jar jar = startLink(user);
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.KAKAO, "kakao-1", "k@kakao.com", true, "보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.KAKAO, "code", state))
                .willReturn(profile);
        willThrow(new CustomException(ErrorCode.SOCIAL_ACCOUNT_IN_USE))
                .given(socialAuthService)
                .linkSocialAccount(7L, profile);
        loginAs(user);

        ResponseEntity<Void> response = linkCallback(jar, state);

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(
                        URI.create(
                                "https://snowthing.org/profile?socialLinkError=SOCIAL_ACCOUNT_IN_USE"));
    }

    @Test
    @DisplayName("쿠키의 연결 회원 id를 바꾸면 서명이 맞지 않아 state 전체가 무효다")
    void linkCallback_TamperedMemberId_Rejected() {
        Jar jar = startLink(member(8L, "member-8"));
        String original = jar.stateCookie.getValue();
        String state = states(jar).get(0).state();
        // 내용 끝의 회원 id 8을 7로 바꾸고 서명은 그대로 둔다.
        int dot = original.lastIndexOf('.');
        String payload = original.substring(0, dot);
        assertThat(payload).endsWith(":8");
        jar.stateCookie =
                new Cookie(
                        OAuthStateCookie.COOKIE_NAME,
                        payload.substring(0, payload.length() - 1) + "7" + original.substring(dot));
        loginAs(member(7L, "member-7"));

        ResponseEntity<Void> response = linkCallback(jar, state);

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/login?error=OAUTH_STATE_INVALID"));
        verify(socialAuthService, never()).linkSocialAccount(any(), any());
    }

    private Jar startPendingSignUp(MockHttpServletResponse callbackResponse) {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.NAVER), anyString()))
                .willReturn(URI.create("https://nid.naver.com/oauth2.0/authorize"));
        Jar jar = new Jar();
        authorize(jar, "naver", "/carpool");
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(
                        SocialProvider.NAVER, "naver-new", "new@naver.com", false, "새보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.NAVER, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile)).willReturn(Optional.empty());
        ResponseEntity<Void> response = callback(jar, "naver", "code", state, callbackResponse);
        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/signup/social"));
        return jar;
    }

    @Test
    @DisplayName("처음 온 소셜 사용자는 로그인되지 않고 동의 화면으로 가며 프로필은 대기 저장소에 둔다")
    void callback_NewUser_RedirectsToConsentWithoutLogin() {
        MockHttpServletResponse callbackResponse = new MockHttpServletResponse();
        startPendingSignUp(callbackResponse);

        verify(socialAuthService, never()).completeSignUp(any(), any());
        verify(securityContextRepository, never()).saveContext(any(), any(), any());
        verify(pendingStore)
                .save(
                        eq(callbackResponse),
                        eq(
                                new OAuthUserProfile(
                                        SocialProvider.NAVER,
                                        "naver-new",
                                        "new@naver.com",
                                        false,
                                        "새보더")),
                        eq("/carpool"));
    }

    private PendingSocialSignUpStore.Consumed consumed(String returnUrl) {
        PendingSocialSignUp pending =
                new PendingSocialSignUp(
                        SocialProvider.NAVER,
                        "naver-new",
                        "new@naver.com",
                        false,
                        "새보더",
                        returnUrl,
                        Instant.parse("2026-10-19T05:10:00Z"));
        return new PendingSocialSignUpStore.Consumed("pending-id", pending);
    }

    @Test
    @DisplayName("동의를 마치면 대기 정보를 한 번 꺼내 회원을 만들고 로그인시키며 대기 쿠키를 지운다")
    void completeSignUp_PendingSession_LogsInAndClearsPending() {
        PendingSocialSignUpStore.Consumed consumed = consumed("/carpool");
        given(pendingStore.consume(any())).willReturn(Optional.of(consumed));
        SocialSignUpRequest request = SocialSignUpRequest.builder().build();
        given(socialAuthService.completeSignUp(eq(consumed.pending().toProfile()), eq(request)))
                .willReturn(activeMember("oauth@users.invalid", "새보더"));
        MockHttpServletResponse httpResponse = new MockHttpServletResponse();

        var response =
                controller.completeSignUp(request, new MockHttpServletRequest(), httpResponse);

        assertThat(response.getBody().returnUrl()).isEqualTo("/carpool");
        verify(pendingStore).clearCookie(httpResponse);
        verify(pendingStore, never()).restore(any());
        verify(securityContextRepository).saveContext(any(SecurityContext.class), any(), any());
        verify(rememberMeServices).loginSuccess(any(), any(), any());
    }

    @Test
    @DisplayName("가입이 검증에서 실패하면 꺼낸 대기 정보를 되돌려 놓는다")
    void completeSignUp_Failure_RestoresPending() {
        PendingSocialSignUpStore.Consumed consumed = consumed("/");
        given(pendingStore.consume(any())).willReturn(Optional.of(consumed));
        willThrow(new CustomException(ErrorCode.OAUTH_SIGNUP_EXPIRED))
                .given(socialAuthService)
                .completeSignUp(any(), any());

        assertThatThrownBy(
                        () ->
                                controller.completeSignUp(
                                        SocialSignUpRequest.builder().build(),
                                        new MockHttpServletRequest(),
                                        new MockHttpServletResponse()))
                .isInstanceOf(CustomException.class);
        verify(pendingStore).restore(consumed);
        verify(securityContextRepository, never()).saveContext(any(), any(), any());
    }

    @Test
    @DisplayName("콜백을 거치지 않았거나 이미 쓴 대기 정보로는 가입할 수 없다")
    void completeSignUp_NoPendingSession_Rejected() {
        given(pendingStore.consume(any())).willReturn(Optional.empty());

        assertThatThrownBy(
                        () ->
                                controller.completeSignUp(
                                        SocialSignUpRequest.builder().build(),
                                        new MockHttpServletRequest(),
                                        new MockHttpServletResponse()))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.OAUTH_SIGNUP_EXPIRED);
        verify(socialAuthService, never()).completeSignUp(any(), any());
    }

    @Test
    @DisplayName("인증 뒤 세션 등록 전에 정지되면 세션을 끊고 로그인 오류로 보낸다")
    void callback_SuspendedDuringLogin_InvalidatesAndRedirectsToLoginError() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.NAVER), anyString()))
                .willReturn(URI.create("https://nid.naver.com/oauth2.0/authorize?state=test"));
        Jar jar = new Jar();
        authorize(jar, "naver", "/carpool");
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.NAVER, "naver-1", "s@naver.com", true, "보더");
        Member member =
                Member.builder()
                        .publicId("member-1")
                        .email("s@naver.com")
                        .nickname("보더")
                        .role(Role.ROLE_USER)
                        .status(MemberStatus.ACTIVE)
                        .build();
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.NAVER, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile)).willReturn(Optional.of(member));
        willThrow(new CustomException(ErrorCode.ACCOUNT_SUSPENDED))
                .given(authService)
                .ensureStillActive("member-1");

        ResponseEntity<Void> response =
                callback(jar, "naver", "code", state, new MockHttpServletResponse());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(response.getHeaders().getLocation().getPath()).isEqualTo("/login");
        assertThat(response.getHeaders().getLocation().getQuery())
                .isEqualTo("error=ACCOUNT_SUSPENDED");
        verify(memberSessionRegistry).invalidateAll("member-1");
        verify(rememberMeServices, never()).loginSuccess(any(), any(), any());
    }

    @Test
    @DisplayName("소셜 인가 시작 후 콜백이 성공하면 로그인되고 returnUrl로 302, state 쿠키는 지워진다")
    void authorizeAndCallback_Success_EstablishesSessionAndRedirects() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.NAVER), anyString()))
                .willReturn(URI.create("https://nid.naver.com/oauth2.0/authorize?state=test"));
        Jar jar = new Jar();
        MockHttpServletRequest authorizeRequest = jar.request();
        MockHttpServletResponse authorizeHttpResponse = new MockHttpServletResponse();

        ResponseEntity<Void> authorizeResponse =
                controller.authorize(
                        "naver",
                        "/carpool",
                        null,
                        null,
                        null,
                        null,
                        authorizeRequest,
                        authorizeHttpResponse);
        jar.take(authorizeHttpResponse);

        assertThat(authorizeResponse.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(authorizeResponse.getHeaders().getLocation())
                .isEqualTo(URI.create("https://nid.naver.com/oauth2.0/authorize?state=test"));
        // 인가 시작은 서버 세션을 만들지 않는다.
        assertThat(authorizeRequest.getSession(false)).isNull();
        Cookie issued = authorizeHttpResponse.getCookie(OAuthStateCookie.COOKIE_NAME);
        assertThat(issued.isHttpOnly()).isTrue();
        assertThat(issued.getPath()).isEqualTo("/api/v1/auth/oauth2");
        assertThat(issued.getMaxAge()).isEqualTo(600);
        assertThat(issued.getAttribute("SameSite")).isEqualTo("Lax");
        OAuthAuthorizationState savedState = states(jar).get(0);
        assertThat(savedState.returnUrl()).isEqualTo("/carpool");

        OAuthUserProfile profile =
                new OAuthUserProfile(
                        SocialProvider.NAVER, "naver-777", "socialuser@naver.com", true, "소셜보더");
        Member member = activeMember("socialuser@naver.com", "소셜보더");
        given(
                        oauth2ExternalClient.fetchUserProfile(
                                SocialProvider.NAVER, "auth-code-123", savedState.state()))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile)).willReturn(Optional.of(member));

        MockHttpServletRequest callbackRequest = jar.request();
        MockHttpServletResponse callbackHttpResponse = new MockHttpServletResponse();
        ResponseEntity<Void> callbackResponse =
                controller.callback(
                        "naver",
                        "auth-code-123",
                        savedState.state(),
                        null,
                        callbackRequest,
                        callbackHttpResponse);

        assertThat(callbackResponse.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(callbackResponse.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/carpool"));
        assertThat(callbackHttpResponse.getCookie(OAuthStateCookie.COOKIE_NAME).getMaxAge())
                .isZero();
        verify(securityContextRepository)
                .saveContext(
                        any(SecurityContext.class), eq(callbackRequest), eq(callbackHttpResponse));
        MockHttpSession session = (MockHttpSession) callbackRequest.getSession(false);
        verify(memberSessionRegistry).register(eq(member.getPublicId()), eq(session));
        assertThat(
                        RecentAuthentication.isWithin(
                                session,
                                Instant.parse("2026-10-19T05:00:00Z"),
                                java.time.Duration.ZERO))
                .isTrue();
    }

    @Test
    @DisplayName("콜백의 state가 일치하지 않으면 OAUTH_STATE_INVALID로 보내고 남은 state는 유지한다")
    void callback_InvalidState_RedirectsToLoginError() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.GOOGLE), anyString()))
                .willReturn(URI.create("https://accounts.google.com/o/oauth2/v2/auth"));
        Jar jar = new Jar();
        authorize(jar, "google", null);

        ResponseEntity<Void> response =
                callback(jar, "google", "code-1", "tampered-state", new MockHttpServletResponse());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/login?error=OAUTH_STATE_INVALID"));
        assertThat(states(jar)).hasSize(1);
    }

    @Test
    @DisplayName("성공한 state를 다시 쓰면 거부한다(재사용)")
    void callback_ReusedState_Rejected() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.GOOGLE), anyString()))
                .willReturn(URI.create("https://accounts.google.com/o/oauth2/v2/auth"));
        Jar jar = new Jar();
        authorize(jar, "google", "/posts");
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.GOOGLE, "g-1", "r@gmail.com", true, "보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.GOOGLE, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile))
                .willReturn(Optional.of(activeMember("r@gmail.com", "보더")));
        callback(jar, "google", "code", state, new MockHttpServletResponse());

        ResponseEntity<Void> replay =
                callback(jar, "google", "code", state, new MockHttpServletResponse());

        assertThat(replay.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/login?error=OAUTH_STATE_INVALID"));
    }

    @Test
    @DisplayName("10분이 지난 state는 읽히지 않는다(만료)")
    void expiredState_IsDropped() {
        OAuthStateCookie later =
                new OAuthStateCookie(
                        "oauth-state-test-key",
                        "unused-fallback",
                        false,
                        Clock.fixed(
                                Instant.parse("2026-10-19T05:10:01Z"), ZoneId.of("Asia/Seoul")));
        MockHttpServletResponse response = new MockHttpServletResponse();
        stateCookie.write(
                response,
                List.of(
                        new OAuthAuthorizationState(
                                SocialProvider.GOOGLE,
                                "s",
                                "/",
                                Instant.parse("2026-10-19T05:10:00Z"),
                                null)));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(response.getCookie(OAuthStateCookie.COOKIE_NAME));

        assertThat(stateCookie.read(request)).hasSize(1);
        assertThat(later.read(request)).isEmpty();
    }

    @Test
    @DisplayName("다른 키로 서명한 쿠키(위조)는 state가 없는 것으로 보고 제공자에 묻지 않는다")
    void callback_ForgedCookie_Rejected() {
        OAuthStateCookie attacker =
                new OAuthStateCookie(
                        "attacker-key",
                        "unused-fallback",
                        false,
                        Clock.fixed(
                                Instant.parse("2026-10-19T05:00:00Z"), ZoneId.of("Asia/Seoul")));
        MockHttpServletResponse forged = new MockHttpServletResponse();
        attacker.write(
                forged,
                List.of(
                        new OAuthAuthorizationState(
                                SocialProvider.GOOGLE,
                                "forged-state",
                                "/",
                                Instant.parse("2026-10-19T05:09:00Z"),
                                7L)));
        Jar jar = new Jar();
        jar.stateCookie = forged.getCookie(OAuthStateCookie.COOKIE_NAME);

        ResponseEntity<Void> response =
                callback(jar, "google", "code", "forged-state", new MockHttpServletResponse());

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/login?error=OAUTH_STATE_INVALID"));
        verify(oauth2ExternalClient, never()).fetchUserProfile(any(), any(), any());
    }

    @Test
    @DisplayName("다른 제공자 콜백에 전달된 state는 소비하지 않아 원래 제공자 콜백에서 쓸 수 있다")
    void callback_WrongProvider_DoesNotConsumePendingState() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.GOOGLE), anyString()))
                .willReturn(URI.create("https://accounts.google.com/o/oauth2/v2/auth"));
        Jar jar = new Jar();
        authorize(jar, "google", "/posts");
        String googleState = states(jar).get(0).state();

        ResponseEntity<Void> wrongProviderResponse =
                callback(
                        jar,
                        "naver",
                        "wrong-provider-code",
                        googleState,
                        new MockHttpServletResponse());
        assertThat(wrongProviderResponse.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/login?error=OAUTH_STATE_INVALID"));
        assertThat(states(jar))
                .extracting(OAuthAuthorizationState::state)
                .containsExactly(googleState);

        OAuthUserProfile profile =
                new OAuthUserProfile(
                        SocialProvider.GOOGLE,
                        "google-provider-check",
                        "rider@gmail.com",
                        true,
                        "보더");
        given(
                        oauth2ExternalClient.fetchUserProfile(
                                SocialProvider.GOOGLE, "google-code", googleState))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile))
                .willReturn(Optional.of(activeMember("rider@gmail.com", "보더")));

        ResponseEntity<Void> googleResponse =
                callback(jar, "google", "google-code", googleState, new MockHttpServletResponse());

        assertThat(googleResponse.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/posts"));
        assertThat(states(jar)).isEmpty();
    }

    @Test
    @DisplayName("두 탭에서 시작한 OAuth 요청은 서로 덮어쓰지 않고 역순 콜백도 각각 성공한다")
    void authorizeAndCallback_TwoPendingStates_BothSucceedInReverseOrder() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.GOOGLE), anyString()))
                .willReturn(URI.create("https://accounts.google.com/o/oauth2/v2/auth"));
        Jar jar = new Jar();
        authorize(jar, "google", "/posts");
        authorize(jar, "google", "/carpool");
        List<OAuthAuthorizationState> saved = states(jar);
        assertThat(saved).hasSize(2);
        OAuthAuthorizationState first = saved.get(0);
        OAuthAuthorizationState second = saved.get(1);

        OAuthUserProfile profile =
                new OAuthUserProfile(
                        SocialProvider.GOOGLE, "google-777", "rider@gmail.com", true, "보더");
        given(
                        oauth2ExternalClient.fetchUserProfile(
                                eq(SocialProvider.GOOGLE), anyString(), anyString()))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile))
                .willReturn(Optional.of(activeMember("rider@gmail.com", "보더")));

        ResponseEntity<Void> secondResponse =
                callback(
                        jar,
                        "google",
                        "second-code",
                        second.state(),
                        new MockHttpServletResponse());
        assertThat(secondResponse.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/carpool"));
        assertThat(states(jar))
                .extracting(OAuthAuthorizationState::state)
                .containsExactly(first.state());

        ResponseEntity<Void> firstResponse =
                callback(jar, "google", "first-code", first.state(), new MockHttpServletResponse());
        assertThat(firstResponse.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/posts"));
        assertThat(states(jar)).isEmpty();
    }

    @Test
    @DisplayName("state 쿠키에는 최근 OAuth 인가 요청을 최대 5개만 보관한다")
    void authorize_MoreThanFiveRequests_KeepsLatestFive() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.NAVER), anyString()))
                .willReturn(URI.create("https://nid.naver.com/oauth2.0/authorize"));
        Jar jar = new Jar();

        for (int index = 0; index < 6; index++) {
            authorize(jar, "naver", "/posts/" + index);
        }

        assertThat(states(jar))
                .extracting(OAuthAuthorizationState::returnUrl)
                .containsExactly("/posts/1", "/posts/2", "/posts/3", "/posts/4", "/posts/5");
    }

    @Test
    @DisplayName("지원하지 않는 공급자 로그인 요청은 OAUTH_PROVIDER_UNSUPPORTED로 거부된다")
    void authorize_UnknownProvider_RedirectsToUnsupportedProviderError() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        ResponseEntity<Void> result =
                controller.authorize(
                        "facebook",
                        null,
                        null,
                        null,
                        null,
                        null,
                        new MockHttpServletRequest(),
                        response);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(result.getHeaders().getLocation())
                .isEqualTo(
                        URI.create("https://snowthing.org/login?error=OAUTH_PROVIDER_UNSUPPORTED"));
        assertThat(response.getCookie(OAuthStateCookie.COOKIE_NAME)).isNull();
    }

    @Test
    @DisplayName("인가 요청 제한을 초과하면 state를 만들기 전에 로그인 오류로 리다이렉트한다")
    void authorize_RateLimitExceeded_DoesNotCreateSession() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        willThrow(new CustomException(ErrorCode.OAUTH_RATE_LIMIT))
                .given(authorizationIpRateLimiter)
                .check("203.0.113.10");

        ResponseEntity<Void> result =
                controller.authorize(
                        "google",
                        null,
                        null,
                        null,
                        null,
                        null,
                        new MockHttpServletRequest(),
                        response);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(result.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/login?error=OAUTH_RATE_LIMIT"));
        assertThat(response.getCookie(OAuthStateCookie.COOKIE_NAME)).isNull();
        verify(oauth2ExternalClient, never())
                .buildAuthorizationUri(eq(SocialProvider.GOOGLE), anyString());
    }

    @Test
    @DisplayName("Open Redirect 공격용 returnUrl은 '/'로 안전하게 정제된다")
    void sanitizeReturnUrl_OpenRedirectAttempts_ReturnsRootPath() {
        assertThat(OAuth2AuthController.sanitizeReturnUrl("https://evil.com")).isEqualTo("/");
        assertThat(OAuth2AuthController.sanitizeReturnUrl("//evil.com")).isEqualTo("/");
        assertThat(OAuth2AuthController.sanitizeReturnUrl("/\\evil.com")).isEqualTo("/");
        assertThat(OAuth2AuthController.sanitizeReturnUrl("/search?q=a b")).isEqualTo("/");
        assertThat(OAuth2AuthController.sanitizeReturnUrl("/posts/123")).isEqualTo("/posts/123");
    }

    @Test
    @DisplayName("returnUrl은 UTF-8 256바이트까지만 받고 넘으면 '/'로 보낸다(한글은 글자당 3바이트)")
    void sanitizeReturnUrl_TooLong_ReturnsRootPath() {
        String atLimit = "/" + "a".repeat(OAuth2AuthController.MAX_RETURN_URL_BYTES - 1);
        String overLimit = atLimit + "b";
        String koreanAtLimit = "/" + "가".repeat(85);
        String koreanOverLimit = koreanAtLimit + "가";

        assertThat(OAuth2AuthController.sanitizeReturnUrl(atLimit)).isEqualTo(atLimit);
        assertThat(OAuth2AuthController.sanitizeReturnUrl(overLimit)).isEqualTo("/");
        assertThat(OAuth2AuthController.sanitizeReturnUrl(koreanAtLimit)).isEqualTo(koreanAtLimit);
        assertThat(OAuth2AuthController.sanitizeReturnUrl(koreanOverLimit)).isEqualTo("/");
    }

    @Test
    @DisplayName("최대 길이 returnUrl로 5번 시작해도 state 쿠키는 브라우저 한도(4KB) 아래다")
    void authorize_MaxLengthReturnUrls_CookieStaysUnderBrowserLimit() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.NAVER), anyString()))
                .willReturn(URI.create("https://nid.naver.com/oauth2.0/authorize"));
        Jar jar = new Jar();
        // 가장 긴 값: 한도 바로 아래의 한글 경로(256바이트)
        String longest = "/" + "가".repeat(85);

        for (int index = 0; index < 6; index++) {
            authorize(jar, "naver", longest);
        }

        assertThat(states(jar)).hasSize(5);
        int cookieBytes =
                OAuthStateCookie.COOKIE_NAME.length() + 1 + jar.stateCookie.getValue().length();
        assertThat(cookieBytes).isLessThan(4000);
    }

    // ===== IKA-148 앱 로그인 =====

    private static final String CHALLENGE =
            Pkce.s256("app-login-code-verifier-0123456789-abcdefghijk");

    @Test
    @DisplayName("앱 로그인은 PKCE S256 challenge가 없으면 시작하지 않는다")
    void authorizeApp_WithoutPkce_Rejected() {
        for (String[] pkce :
                new String[][] {{null, null}, {CHALLENGE, "plain"}, {"short", "S256"}}) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            ResponseEntity<Void> result =
                    controller.authorize(
                            "google",
                            "/",
                            "1",
                            null,
                            pkce[0],
                            pkce[1],
                            new MockHttpServletRequest(),
                            response);

            assertThat(result.getHeaders().getLocation().toString())
                    .endsWith("error=APP_PKCE_REQUIRED");
            assertThat(response.getCookie(OAuthStateCookie.COOKIE_NAME)).isNull();
        }
    }

    @Test
    @DisplayName("앱 로그인 state에는 PKCE challenge가 함께 서명된다")
    void authorizeApp_StoresChallenge() {
        Jar jar = startAppLogin(SocialProvider.NAVER);

        assertThat(states(jar).get(0).codeChallenge()).isEqualTo(CHALLENGE);
    }

    private ResponseEntity<Void> authorizeApp(Jar jar, String provider, String redirectUri) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        ResponseEntity<Void> result =
                controller.authorize(
                        provider,
                        "/",
                        "1",
                        redirectUri,
                        CHALLENGE,
                        "S256",
                        jar.request(),
                        response);
        jar.take(response);
        return result;
    }

    private Jar startAppLogin(SocialProvider provider) {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(provider), anyString()))
                .willReturn(URI.create("https://provider.example/authorize"));
        Jar jar = new Jar();
        authorizeApp(jar, provider.name().toLowerCase(), null);
        return jar;
    }

    @Test
    @DisplayName("앱 로그인 시작은 기본 앱 주소를 state에 함께 서명해 둔다")
    void authorizeApp_StoresDefaultRedirectUri() {
        Jar jar = startAppLogin(SocialProvider.GOOGLE);

        assertThat(states(jar))
                .singleElement()
                .extracting(OAuthAuthorizationState::appRedirectUri)
                .isEqualTo("snowthing://auth/callback");
    }

    @Test
    @DisplayName("허용 목록에 있는 다른 앱 주소는 그대로 쓴다")
    void authorizeApp_AllowedCustomRedirectUri() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.KAKAO), anyString()))
                .willReturn(URI.create("https://kauth.kakao.com/oauth/authorize"));
        Jar jar = new Jar();

        authorizeApp(jar, "kakao", "exp://127.0.0.1:8081/--/auth/callback");

        assertThat(states(jar).get(0).appRedirectUri())
                .isEqualTo("exp://127.0.0.1:8081/--/auth/callback");
    }

    @Test
    @DisplayName("허용 목록 밖 앱 주소는 거부하고 그 주소로 보내지 않는다(오픈 리다이렉트 금지)")
    void authorizeApp_RedirectUriNotAllowed_Rejected() {
        Jar jar = new Jar();

        ResponseEntity<Void> response = authorizeApp(jar, "google", "https://evil.example/steal");

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(
                        URI.create("https://snowthing.org/login?error=APP_REDIRECT_NOT_ALLOWED"));
        assertThat(states(jar)).isEmpty();
        verify(oauth2ExternalClient, never()).buildAuthorizationUri(any(), anyString());
    }

    @Test
    @DisplayName("앞부분만 같은 주소도 허용 목록 밖이다")
    void authorizeApp_PrefixOfAllowedUri_Rejected() {
        ResponseEntity<Void> response =
                authorizeApp(new Jar(), "google", "snowthing://auth/callback.evil");

        assertThat(response.getHeaders().getLocation().toString())
                .endsWith("error=APP_REDIRECT_NOT_ALLOWED");
    }

    @Test
    @DisplayName("토큰 인증이 꺼져 있으면 앱 로그인을 시작하지 않는다")
    void authorizeApp_TokenAuthDisabled_Rejected() {
        given(appTokenService.isAvailable()).willReturn(false);

        ResponseEntity<Void> response = authorizeApp(new Jar(), "google", null);

        assertThat(response.getHeaders().getLocation().toString())
                .endsWith("error=APP_LOGIN_UNAVAILABLE");
    }

    @Test
    @DisplayName("앱 로그인 콜백은 웹 세션 없이 1회용 코드를 앱 주소로 보낸다")
    void callbackApp_ExistingMember_RedirectsToAppWithCode() {
        Jar jar = startAppLogin(SocialProvider.NAVER);
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.NAVER, "n-1", "a@naver.com", true, "보더");
        Member member = activeMember("a@naver.com", "보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.NAVER, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile)).willReturn(Optional.of(member));
        given(appTokenService.issueExchangeCode(member, CHALLENGE)).willReturn("one-time-code");

        ResponseEntity<Void> response =
                callback(jar, "naver", "code", state, new MockHttpServletResponse());

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("snowthing://auth/callback?code=one-time-code"));
        verify(securityContextRepository, never()).saveContext(any(), any(), any());
        verify(rememberMeServices, never()).loginSuccess(any(), any(), any());
    }

    @Test
    @DisplayName("앱 로그인 중 제공자 오류는 앱 주소로 error를 보낸다")
    void callbackApp_ProviderError_RedirectsToAppWithError() {
        Jar jar = startAppLogin(SocialProvider.GOOGLE);
        String state = states(jar).get(0).state();

        ResponseEntity<Void> response =
                controller.callback(
                        "google",
                        null,
                        state,
                        "access_denied",
                        jar.request(),
                        new MockHttpServletResponse());

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(
                        URI.create("snowthing://auth/callback?error=OAUTH_AUTHENTICATION_FAILED"));
        verify(appTokenService, never()).issueExchangeCode(any(), any());
    }

    @Test
    @DisplayName("정지된 회원의 앱 로그인은 코드를 만들지 않고 앱으로 error를 보낸다")
    void callbackApp_SuspendedMember_RedirectsWithError() {
        Jar jar = startAppLogin(SocialProvider.GOOGLE);
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.GOOGLE, "g-9", "s@gmail.com", true, "보더");
        Member member = activeMember("s@gmail.com", "보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.GOOGLE, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile)).willReturn(Optional.of(member));
        willThrow(
                        new com.ikae.snowthing.global.exception.AccountSuspendedException(
                                java.time.LocalDateTime.parse("2026-10-20T00:00:00")))
                .given(authService)
                .ensureStillActive(any());

        ResponseEntity<Void> response =
                callback(jar, "google", "code", state, new MockHttpServletResponse());

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("snowthing://auth/callback?error=ACCOUNT_SUSPENDED"));
        verify(appTokenService, never()).issueExchangeCode(any(), any());
    }

    @Test
    @DisplayName("앱에서 처음 온 사용자는 앱 주소를 대기 정보에 담고 동의 화면으로 간다")
    void callbackApp_NewMember_SavesPendingWithAppRedirect() {
        Jar jar = startAppLogin(SocialProvider.KAKAO);
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.KAKAO, "k-1", "n@kakao.com", true, "보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.KAKAO, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile)).willReturn(Optional.empty());
        MockHttpServletResponse httpResponse = new MockHttpServletResponse();

        ResponseEntity<Void> response = callback(jar, "kakao", "code", state, httpResponse);

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("https://snowthing.org/signup/social"));
        verify(pendingStore)
                .save(httpResponse, profile, "/", "snowthing://auth/callback", CHALLENGE);
    }

    @Test
    @DisplayName("앱에서 시작한 가입을 마치면 웹 로그인 없이 코드가 담긴 앱 주소를 돌려준다")
    void completeSignUp_AppPending_ReturnsAppRedirectWithCode() {
        PendingSocialSignUp pending =
                new PendingSocialSignUp(
                        SocialProvider.NAVER,
                        "naver-app",
                        "app@naver.com",
                        false,
                        "앱보더",
                        "/",
                        Instant.parse("2026-10-19T05:10:00Z"),
                        "snowthing://auth/callback",
                        CHALLENGE);
        given(pendingStore.consume(any()))
                .willReturn(Optional.of(new PendingSocialSignUpStore.Consumed("id", pending)));
        SocialSignUpRequest request = SocialSignUpRequest.builder().build();
        Member member = activeMember("app@naver.com", "앱보더");
        given(socialAuthService.completeSignUp(eq(pending.toProfile()), eq(request)))
                .willReturn(member);
        given(appTokenService.issueExchangeCode(member, CHALLENGE)).willReturn("signup-code");
        MockHttpServletResponse httpResponse = new MockHttpServletResponse();

        var response =
                controller.completeSignUp(request, new MockHttpServletRequest(), httpResponse);

        assertThat(response.getBody().appRedirectUrl())
                .isEqualTo("snowthing://auth/callback?code=signup-code");
        verify(pendingStore).clearCookie(httpResponse);
        verify(securityContextRepository, never()).saveContext(any(), any(), any());
    }

    @Test
    @DisplayName("웹 로그인 state는 앱 주소 없이 쓰고 읽는다")
    void stateCookie_WebEntry_HasNoAppRedirect() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        stateCookie.write(
                response,
                List.of(
                        new OAuthAuthorizationState(
                                SocialProvider.GOOGLE,
                                "s",
                                "/",
                                Instant.parse("2026-10-19T05:09:00Z"),
                                null)));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(response.getCookie(OAuthStateCookie.COOKIE_NAME));

        assertThat(stateCookie.read(request))
                .singleElement()
                .extracting(OAuthAuthorizationState::appRedirectUri)
                .isNull();
    }

    @Test
    @DisplayName("앱 로그인 중 회원이 사라지면(MEMBER_NOT_FOUND) 500 대신 앱으로 error를 보낸다")
    void callbackApp_MemberGone_RedirectsWithError() {
        Jar jar = startAppLogin(SocialProvider.GOOGLE);
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(SocialProvider.GOOGLE, "g-gone", "g@gmail.com", true, "보더");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.GOOGLE, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile))
                .willReturn(Optional.of(activeMember("g@gmail.com", "보더")));
        willThrow(
                        new com.ikae.snowthing.global.exception.CustomAuthException(
                                ErrorCode.MEMBER_NOT_FOUND))
                .given(authService)
                .ensureStillActive(any());

        ResponseEntity<Void> response =
                callback(jar, "google", "code", state, new MockHttpServletResponse());

        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("snowthing://auth/callback?error=MEMBER_NOT_FOUND"));
    }

    // ===== IKA-150 Apple =====

    @Test
    @DisplayName("Apple form_post 콜백은 이름을 맡기고 같은 주소의 GET으로 303 이동만 한다")
    void appleFormPost_StashesNameAndRedirectsToGet() {
        ResponseEntity<Void> response =
                controller.appleFormPostCallback(
                        "apple-code",
                        "state-1",
                        null,
                        "{\"name\":{\"firstName\":\"길동\",\"lastName\":\"홍\"}}",
                        new MockHttpServletRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        assertThat(response.getHeaders().getLocation())
                .isEqualTo(
                        URI.create(
                                "/api/v1/auth/oauth2/callback/apple?code=apple-code&state=state-1"));
        verify(appleNameStash).put("state-1", "홍길동");
        verify(oauth2ExternalClient, never()).fetchUserProfile(any(), any(), any());
    }

    @Test
    @DisplayName("Apple에서 취소하면 error를 GET 콜백으로 넘긴다")
    void appleFormPost_Error_ForwardsError() {
        ResponseEntity<Void> response =
                controller.appleFormPostCallback(
                        null,
                        "state-1",
                        "user_cancelled_authorize",
                        null,
                        new MockHttpServletRequest());

        assertThat(response.getHeaders().getLocation().toString())
                .isEqualTo(
                        "/api/v1/auth/oauth2/callback/apple?state=state-1&error=user_cancelled_authorize");
    }

    @Test
    @DisplayName("기존 회원이 다시 로그인하면 새 제공자 토큰을 저장하게 한다")
    void callback_ExistingMember_RemembersProviderToken() {
        given(oauth2ExternalClient.buildAuthorizationUri(eq(SocialProvider.APPLE), anyString()))
                .willReturn(URI.create("https://appleid.apple.com/auth/authorize"));
        Jar jar = new Jar();
        authorize(jar, "apple", "/");
        String state = states(jar).get(0).state();
        OAuthUserProfile profile =
                new OAuthUserProfile(
                        SocialProvider.APPLE, "001.a", "a@icloud.com", true, null, "web rt");
        given(oauth2ExternalClient.fetchUserProfile(SocialProvider.APPLE, "code", state))
                .willReturn(profile);
        given(socialAuthService.findMemberForLogin(profile))
                .willReturn(Optional.of(activeMember("a@icloud.com", "애플보더")));

        callback(jar, "apple", "code", state, new MockHttpServletResponse());

        verify(socialAuthService).rememberProviderToken(profile);
    }

    @Test
    @DisplayName("앱 가입에서 코드 발급이 실패하면 대기 정보를 되돌리고 대기 쿠키는 지우지 않는다")
    void completeSignUp_AppCodeFailure_RestoresPending() {
        PendingSocialSignUp pending =
                new PendingSocialSignUp(
                        SocialProvider.NAVER,
                        "naver-app",
                        "app@naver.com",
                        false,
                        "앱보더",
                        "/",
                        Instant.parse("2026-10-19T05:10:00Z"),
                        "snowthing://auth/callback",
                        CHALLENGE);
        PendingSocialSignUpStore.Consumed consumed =
                new PendingSocialSignUpStore.Consumed("id", pending);
        given(pendingStore.consume(any())).willReturn(Optional.of(consumed));
        Member member = activeMember("app@naver.com", "앱보더");
        given(socialAuthService.completeSignUp(any(), any())).willReturn(member);
        willThrow(new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE))
                .given(appTokenService)
                .issueExchangeCode(member, CHALLENGE);
        MockHttpServletResponse httpResponse = new MockHttpServletResponse();

        assertThatThrownBy(
                        () ->
                                controller.completeSignUp(
                                        SocialSignUpRequest.builder().build(),
                                        new MockHttpServletRequest(),
                                        httpResponse))
                .isInstanceOf(CustomException.class);
        verify(pendingStore).restore(consumed);
        verify(pendingStore, never()).clearCookie(any());
    }

    @Test
    @DisplayName("Apple POST 콜백이 IP 한도를 넘으면 이름을 맡기지 않고 GET으로만 넘긴다")
    void appleFormPost_RateLimited_SkipsStash() {
        willThrow(new CustomException(ErrorCode.OAUTH_RATE_LIMIT))
                .given(authorizationIpRateLimiter)
                .check(anyString());

        ResponseEntity<Void> response =
                controller.appleFormPostCallback(
                        "apple-code",
                        "state-1",
                        null,
                        "{\"name\":{\"firstName\":\"길동\",\"lastName\":\"홍\"}}",
                        new MockHttpServletRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        verify(appleNameStash, never()).put(any(), any());
    }

    @Test
    @DisplayName("코드 없는 Apple POST(취소, 위조)는 이름을 맡기지 않는다")
    void appleFormPost_WithoutCode_SkipsStash() {
        controller.appleFormPostCallback(
                null,
                "state-1",
                "user_cancelled_authorize",
                "{\"name\":{\"firstName\":\"a\"}}",
                new MockHttpServletRequest());

        verify(appleNameStash, never()).put(any(), any());
    }
}
