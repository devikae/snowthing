package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;

/** Redis 장애 때 로그인 쿠키 발급 규칙(02_token.md 11장)을 Spring 없이 본다. */
class TokenCookieIssuerTest {

    @Test
    @DisplayName("Redis가 실패해도 로그인은 액세스 쿠키만 내려주고 예외를 던지지 않는다")
    void redisDownIssuesAccessOnly() {
        AccessTokenService accessTokenService = mock(AccessTokenService.class);
        RefreshTokenStore refreshTokenStore = mock(RefreshTokenStore.class);
        given(accessTokenService.issue(eq("member-1"), any(), anyString(), any(Instant.class)))
                .willReturn("signed.jwt.value");
        given(refreshTokenStore.issue(anyString(), anyString(), anyBoolean(), any()))
                .willThrow(new RedisConnectionFailureException("down"));
        given(refreshTokenStore.cookieMaxAge(false)).willReturn(Duration.ofDays(30));
        TokenCookieIssuer issuer =
                new TokenCookieIssuer(
                        accessTokenService, refreshTokenStore, enabledProperties(), true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        issuer.issueOnLogin(new MockHttpServletRequest(), response, member(), Instant.now());

        Cookie access = response.getCookie("SNOWTHING_ACCESS");
        assertThat(access).isNotNull();
        assertThat(access.getValue()).isEqualTo("signed.jwt.value");
        assertThat(access.getSecure()).isTrue();
        assertThat(response.getCookie("SNOWTHING_REFRESH")).isNull();
    }

    private static Member member() {
        return Member.builder()
                .publicId("member-1")
                .email("issuer@example.com")
                .nickname("발급")
                .role(Role.ROLE_USER)
                .status(MemberStatus.ACTIVE)
                .build();
    }

    private static TokenAuthProperties enabledProperties() {
        return new TokenAuthProperties(
                true,
                "",
                "",
                true,
                "snowthing",
                "snowthing-api",
                Duration.ofMinutes(15),
                Duration.ofDays(30),
                Duration.ofMinutes(60),
                Duration.ofHours(8),
                Duration.ofSeconds(60),
                "SNOWTHING_ACCESS",
                "SNOWTHING_REFRESH",
                "/api/v1/auth/refresh");
    }
}
