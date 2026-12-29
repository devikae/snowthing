package com.ikae.snowthing.global.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 최근에 로그인했는지 판단한다. 액세스 토큰 필터가 검증한 토큰의 {@code auth_time}(처음 로그인 시각)을 요청 속성으로 받아 본다(IKA-134).
 *
 * <p>IKA-139로 세션이 없어져 세션에 남기던 로그인 시각은 쓰지 않는다. 재발급은 auth_time을 이어받으므로 30일 동안 자동으로 이어진 로그인은 최근 로그인이
 * 아니다.
 */
public final class RecentAuthentication {

    /** 액세스 토큰 필터가 검증한 토큰의 auth_time을 담는 요청 속성. 요청 안에서만 살아 있다. */
    public static final String TOKEN_AUTH_TIME_ATTRIBUTE =
            RecentAuthentication.class.getName() + ".TOKEN_AUTH_TIME";

    private RecentAuthentication() {}

    /** 토큰의 auth_time이 maxAge 안이면 true. 토큰으로 인증되지 않은 요청은 false다. */
    public static boolean isWithin(HttpServletRequest request, Instant now, Duration maxAge) {
        if (request == null) {
            return false;
        }
        if (request.getAttribute(TOKEN_AUTH_TIME_ATTRIBUTE) instanceof Instant tokenAuthTime) {
            long age = now.toEpochMilli() - tokenAuthTime.toEpochMilli();
            return age >= 0 && age <= maxAge.toMillis();
        }
        return false;
    }

    /** 액세스 토큰 필터가 검증한 토큰의 auth_time. 토큰으로 인증되지 않은 요청은 비어 있다. */
    public static Optional<Instant> authenticatedAt(HttpServletRequest request) {
        if (request != null
                && request.getAttribute(TOKEN_AUTH_TIME_ATTRIBUTE)
                        instanceof Instant tokenAuthTime) {
            return Optional.of(tokenAuthTime);
        }
        return Optional.empty();
    }
}
