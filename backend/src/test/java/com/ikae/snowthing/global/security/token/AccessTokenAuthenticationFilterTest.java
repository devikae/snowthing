package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
    @DisplayName("이미 인증된 요청(봇 위임, API 토큰)은 쿠키를 읽지 않고 그대로 둔다")
    void alreadyAuthenticatedIsLeftAlone() throws Exception {
        for (CustomUserDetails principal :
                new CustomUserDetails[] {
                    new BotDelegatedUserDetails(member),
                    new ApiTokenUserDetails(member, 1L, Set.of(ApiTokenScope.READ))
                }) {
            authenticate(principal);
            filter.doFilter(
                    new MockHttpServletRequest(),
                    new MockHttpServletResponse(),
                    new MockFilterChain());
        }

        verify(accessTokenService, never()).verify(any());
        verifyNoInteractions(memberRepository);
    }

    @Test
    @DisplayName("Authorization Bearer 헤더가 있으면 쿠키를 읽지 않는다")
    void bearerRequestIsIgnored() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer something");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(accessTokenService, never()).verify(any());
        verifyNoInteractions(tokenCookieIssuer, memberRepository);
    }

    @Test
    @DisplayName("IKA-139 서명은 맞고 만료만 된 토큰이면 만료 표시 속성과 응답 헤더를 붙이고 비로그인으로 넘긴다")
    void expiredTokenMarksResponse() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/posts");
        MockHttpServletResponse response = new MockHttpServletResponse();
        given(tokenCookieIssuer.readAccessCookie(request)).willReturn("expired");
        given(accessTokenService.verify("expired")).willReturn(java.util.Optional.empty());
        given(accessTokenService.readIgnoringExpiry("expired"))
                .willReturn(
                        java.util.Optional.of(
                                new AccessTokenClaims(
                                        "member-1",
                                        "sid",
                                        java.time.Instant.EPOCH,
                                        java.time.Instant.EPOCH,
                                        java.time.Instant.EPOCH,
                                        "jti")));

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getHeader(AccessTokenAuthenticationFilter.TOKEN_EXPIRED_HEADER))
                .isEqualTo("1");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(request.getAttribute(AccessTokenAuthenticationFilter.TOKEN_EXPIRED_ATTRIBUTE))
                .isEqualTo(Boolean.TRUE);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(memberRepository);
    }

    @Test
    @DisplayName("토큰 검증이 실패하면 회원을 읽지 않고 비로그인으로 넘기며 만료 표시도 붙이지 않는다")
    void invalidTokenStaysAnonymous() throws Exception {
        given(accessTokenService.verify(any())).willReturn(java.util.Optional.empty());
        MockHttpServletRequest request = new MockHttpServletRequest();
        given(tokenCookieIssuer.readAccessCookie(request)).willReturn("garbage");

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());

        verifyNoInteractions(memberRepository);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(response.getHeader(AccessTokenAuthenticationFilter.TOKEN_EXPIRED_HEADER))
                .isNull();
    }

    private void authenticate(CustomUserDetails principal) {
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(
                                principal, null, principal.getAuthorities()));
    }
}
