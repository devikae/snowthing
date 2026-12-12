package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.ikae.snowthing.domain.apitoken.entity.ApiTokenScope;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.security.ApiTokenUserDetails;
import com.ikae.snowthing.global.security.BotDelegatedUserDetails;
import com.ikae.snowthing.global.security.CustomUserDetails;

/** 세션 전환(쿠키 발급)이 일반 세션 회원에게만 일어나는지 본다. 봇 위임, API 토큰 주체와 Bearer 요청은 건드리지 않는다. */
class AccessTokenAuthenticationFilterTest {

    private AccessTokenService accessTokenService;
    private TokenCookieIssuer tokenCookieIssuer;
    private MemberRepository memberRepository;
    private AccessTokenAuthenticationFilter filter;
    private final Member member =
            Member.builder()
                    .publicId("member-1")
                    .email("filter@example.com")
                    .nickname("필터")
                    .role(Role.ROLE_USER)
                    .status(MemberStatus.ACTIVE)
                    .build();

    @BeforeEach
    void setUp() {
        accessTokenService = mock(AccessTokenService.class);
        tokenCookieIssuer = mock(TokenCookieIssuer.class);
        memberRepository = mock(MemberRepository.class);
        given(accessTokenService.isEnabled()).willReturn(true);

        filter =
                new AccessTokenAuthenticationFilter(
                        accessTokenService, tokenCookieIssuer, memberRepository);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("세션으로 인증된 일반 회원은 액세스 쿠키가 없으면 토큰을 받는다")
    void sessionMemberIsUpgraded() throws Exception {
        authenticate(new CustomUserDetails(member));
        MockHttpServletRequest request = requestWithSession();

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(tokenCookieIssuer)
                .upgradeSession(any(), any(), eq("member-1"), any(), eq(Role.ROLE_USER), any());
    }

    @Test
    @DisplayName("봇 위임 주체와 API 토큰 주체에는 토큰을 내려주지 않는다")
    void delegatedAndApiTokenPrincipalsAreNotUpgraded() throws Exception {
        for (CustomUserDetails principal :
                new CustomUserDetails[] {
                    new BotDelegatedUserDetails(member),
                    new ApiTokenUserDetails(member, 1L, Set.of(ApiTokenScope.READ))
                }) {
            authenticate(principal);
            filter.doFilter(
                    requestWithSession(), new MockHttpServletResponse(), new MockFilterChain());
        }

        verify(tokenCookieIssuer, never()).upgradeSession(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Authorization Bearer 헤더가 있으면 쿠키를 읽지도, 토큰을 내려주지도 않는다")
    void bearerRequestIsIgnored() throws Exception {
        authenticate(new CustomUserDetails(member));
        MockHttpServletRequest request = requestWithSession();
        request.addHeader("Authorization", "Bearer something");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(tokenCookieIssuer, never()).upgradeSession(any(), any(), any(), any(), any(), any());
        verify(accessTokenService, never()).verify(any());
    }

    @Test
    @DisplayName("플래그가 꺼져 있으면 아무것도 하지 않는다")
    void disabledDoesNothing() throws Exception {
        given(accessTokenService.isEnabled()).willReturn(false);
        authenticate(new CustomUserDetails(member));

        filter.doFilter(requestWithSession(), new MockHttpServletResponse(), new MockFilterChain());

        verifyNoInteractions(tokenCookieIssuer, memberRepository);
        verify(accessTokenService, never()).verify(any());
    }

    @Test
    @DisplayName("세션이 없는 비로그인 요청에서 토큰 검증이 실패하면 회원을 읽지 않고 비로그인으로 넘긴다")
    void invalidTokenStaysAnonymous() throws Exception {
        given(accessTokenService.verify(any())).willReturn(java.util.Optional.empty());
        MockHttpServletRequest request = new MockHttpServletRequest();
        given(tokenCookieIssuer.readAccessCookie(request)).willReturn("garbage");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verifyNoInteractions(memberRepository);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private void authenticate(CustomUserDetails principal) {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(
                                principal, null, principal.getAuthorities()));
    }

    private static MockHttpServletRequest requestWithSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(new MockHttpSession());
        return request;
    }
}
