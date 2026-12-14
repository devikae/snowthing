package com.ikae.snowthing.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** 세션 없이 액세스 토큰의 auth_time만으로 최근 로그인을 판단한다(IKA-138, 설계 8장). */
class RecentAuthenticationTest {

    private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
    private static final Duration TEN_MINUTES = Duration.ofMinutes(10);

    private static MockHttpServletRequest tokenRequest(Instant authTime) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(RecentAuthentication.TOKEN_AUTH_TIME_ATTRIBUTE, authTime);
        return request;
    }

    @Test
    @DisplayName("auth_time이 정확히 10분 전이면 최근 로그인이다")
    void exactlyTenMinutes_IsRecent() {
        assertThat(
                        RecentAuthentication.isWithin(
                                tokenRequest(NOW.minus(TEN_MINUTES)), NOW, TEN_MINUTES))
                .isTrue();
    }

    @Test
    @DisplayName("10분하고 1밀리초가 지나면 최근 로그인이 아니다")
    void justOverTenMinutes_IsNotRecent() {
        assertThat(
                        RecentAuthentication.isWithin(
                                tokenRequest(NOW.minus(TEN_MINUTES).minusMillis(1)),
                                NOW,
                                TEN_MINUTES))
                .isFalse();
    }

    @Test
    @DisplayName("재발급이 이어받은 auth_time 0(자동 로그인)은 최근 로그인이 아니다")
    void epochAuthTime_IsNotRecent() {
        assertThat(RecentAuthentication.isWithin(tokenRequest(Instant.EPOCH), NOW, TEN_MINUTES))
                .isFalse();
    }

    @Test
    @DisplayName("세션도 토큰도 없으면 최근 로그인이 아니다")
    void noSessionNoToken_IsNotRecent() {
        assertThat(RecentAuthentication.isWithin(new MockHttpServletRequest(), NOW, TEN_MINUTES))
                .isFalse();
    }
}
