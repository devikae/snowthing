package com.ikae.snowthing.global.security.token;

import java.time.Instant;

/**
 * 서명 검사를 통과한 액세스 토큰의 클레임. 권한은 토큰에 없다. 권한과 상태는 요청마다 DB에서 읽은 회원으로 정한다.
 *
 * @param sessionId sid 클레임. 이 로그인(기기)의 리프레시 family id
 */
public record AccessTokenClaims(
        String publicId,
        String sessionId,
        Instant authTime,
        Instant issuedAt,
        Instant expiresAt,
        String tokenId) {}
