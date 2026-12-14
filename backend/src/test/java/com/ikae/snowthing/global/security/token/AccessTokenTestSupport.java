package com.ikae.snowthing.global.security.token;

import java.time.Instant;

/** 다른 패키지 테스트가 지난 시각으로 발급한 토큰(만료 토큰)을 만들 때 쓴다. */
public final class AccessTokenTestSupport {

    private AccessTokenTestSupport() {}

    public static String issueAt(
            AccessTokenService service,
            String publicId,
            String sid,
            Instant authTime,
            Instant issuedAt) {
        return service.issueAt(publicId, sid, authTime, issuedAt);
    }
}
