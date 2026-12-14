package com.ikae.snowthing.global.security.token;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 토큰 인증 설정(IKA-134, 설계 docs/conception/040_msa_transition/02_token.md).
 *
 * <p>{@code enabled}가 false면 토큰을 발급하지도 읽지도 않는다. 세션 로그인은 플래그와 상관없이 지금 그대로 돈다.
 *
 * @param enabled 토큰 발급과 검증을 켠다. 기본 꺼짐
 * @param signingJwk 서명용 EC P-256 개인키 JWK(JSON, {@code kid} 포함). 비밀값이다
 * @param verificationJwks 검증에만 쓰는 공개키 JWK Set(JSON). 키를 바꿀 때 옛 공개키를 여기에 남긴다. 서명 키의 공개키는 자동으로 들어간다
 * @param allowEphemeralKey 서명 키가 없을 때 기동마다 임시 키를 만들어도 되는지. 로컬과 테스트만 켠다
 */
@ConfigurationProperties(prefix = "snowthing.auth.token")
public record TokenAuthProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String signingJwk,
        @DefaultValue("") String verificationJwks,
        @DefaultValue("false") boolean allowEphemeralKey,
        @DefaultValue("snowthing") String issuer,
        @DefaultValue("snowthing-api") String audience,
        @DefaultValue("15m") Duration accessTokenTtl,
        @DefaultValue("30d") Duration refreshTokenTtl,
        @DefaultValue("60m") Duration adminRefreshIdleTtl,
        @DefaultValue("8h") Duration adminRefreshAbsoluteTtl,
        @DefaultValue("60s") Duration refreshGracePeriod,
        @DefaultValue("SNOWTHING_ACCESS") String accessCookieName,
        @DefaultValue("SNOWTHING_REFRESH") String refreshCookieName,
        @DefaultValue("/api/v1/auth/refresh") String refreshCookiePath) {}
