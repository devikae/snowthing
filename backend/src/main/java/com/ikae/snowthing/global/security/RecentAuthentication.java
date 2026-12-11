package com.ikae.snowthing.global.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * 이 세션에서 마지막으로 로그인한 시각을 세션에 남긴다. 세션 생성 시각은 로그인 전 소셜 인증 state를 담을 때 이미 정해지고 로그인 때 세션 id만 바뀌므로 로그인
 * 시각으로 쓸 수 없다.
 *
 * <p>액세스 토큰으로 인증한 요청(IKA-134)은 토큰의 {@code auth_time}을 요청 속성으로 받아 같은 규칙으로 판단한다.
 */
public final class RecentAuthentication {

    static final String SESSION_ATTRIBUTE = "SNOWTHING_AUTHENTICATED_AT";

    /** 액세스 토큰 필터가 검증한 토큰의 auth_time을 담는 요청 속성. 요청 안에서만 살아 있다. */
    public static final String TOKEN_AUTH_TIME_ATTRIBUTE =
            RecentAuthentication.class.getName() + ".TOKEN_AUTH_TIME";

    private RecentAuthentication() {}

    public static void mark(HttpSession session, Instant now) {
        session.setAttribute(SESSION_ATTRIBUTE, now.toEpochMilli());
    }

    /** 세션에 남긴 로그인 시각. 기록이 없거나 무효화된 세션이면 비어 있다. */
    public static Optional<Instant> authenticatedAt(HttpSession session) {
        if (session == null) {
            return Optional.empty();
        }
        Object value;
        try {
            value = session.getAttribute(SESSION_ATTRIBUTE);
        } catch (IllegalStateException invalidated) {
            return Optional.empty();
        }
        if (!(value instanceof Long authenticatedAt)) {
            return Optional.empty();
        }
        return Optional.of(Instant.ofEpochMilli(authenticatedAt));
    }

    /** 기록이 없는 세션(이 기능 배포 전에 로그인한 세션 포함)은 오래된 로그인으로 본다. */
    public static boolean isWithin(HttpSession session, Instant now, Duration maxAge) {
        return authenticatedAt(session).map(at -> isWithin(at, now, maxAge)).orElse(false);
    }

    /**
     * 세션 기록을 먼저 보고, 없으면 액세스 토큰의 auth_time을 본다. 세션과 토큰이 함께 오면 세션이 인증을 맡으므로(필터가 토큰을 읽지 않음) 세션 기록이
     * 기준이다.
     */
    public static boolean isWithin(HttpServletRequest request, Instant now, Duration maxAge) {
        if (request == null) {
            return false;
        }
        Optional<Instant> fromSession = authenticatedAt(request.getSession(false));
        if (fromSession.isPresent()) {
            return isWithin(fromSession.get(), now, maxAge);
        }
        if (request.getAttribute(TOKEN_AUTH_TIME_ATTRIBUTE) instanceof Instant tokenAuthTime) {
            return isWithin(tokenAuthTime, now, maxAge);
        }
        return false;
    }

    /**
     * 세션 기록을 먼저 보고, 없으면 액세스 토큰의 auth_time을 본다. 기준은 {@link #isWithin(HttpServletRequest, Instant,
     * Duration)}과 같다.
     */
    public static Optional<Instant> authenticatedAt(HttpServletRequest request) {
        if (request == null) {
            return Optional.empty();
        }
        Optional<Instant> fromSession = authenticatedAt(request.getSession(false));
        if (fromSession.isPresent()) {
            return fromSession;
        }
        if (request.getAttribute(TOKEN_AUTH_TIME_ATTRIBUTE) instanceof Instant tokenAuthTime) {
            return Optional.of(tokenAuthTime);
        }
        return Optional.empty();
    }

    private static boolean isWithin(Instant authenticatedAt, Instant now, Duration maxAge) {
        long age = now.toEpochMilli() - authenticatedAt.toEpochMilli();
        return age >= 0 && age <= maxAge.toMillis();
    }
}
