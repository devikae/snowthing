package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** 키 읽기(빠른 실패), 키 교체, 클레임 검사를 Spring 없이 본다. */
class AccessTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-09T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    @DisplayName("플래그를 켰는데 서명 키가 없고 임시 키도 허용하지 않으면(운영) 기동이 실패한다")
    void enabledWithoutKeyFailsFast() {
        assertThatThrownBy(() -> new AccessTokenService(properties(true, "", "", false), CLOCK))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SNOWTHING_TOKEN_SIGNING_JWK");
    }

    @Test
    @DisplayName("플래그가 꺼져 있으면 키 없이 뜨고 어떤 토큰도 받지 않는다")
    void disabledNeedsNoKey() throws Exception {
        AccessTokenService service =
                new AccessTokenService(properties(false, "", "", false), CLOCK);

        assertThat(service.isEnabled()).isFalse();
        assertThat(service.verify(sign(newKey("k1"), claims(NOW)))).isEmpty();
    }

    @Test
    @DisplayName("공개키나 다른 곡선 키, kid 없는 키, 깨진 값은 서명 키로 받지 않고 값을 메시지에 싣지 않는다")
    void rejectsBadSigningKeys() throws Exception {
        ECKey key = newKey("k1");
        ECKey p384 = new ECKeyGenerator(Curve.P_384).keyID("k384").generate();
        ECKey noKid = new ECKeyGenerator(Curve.P_256).generate();
        for (String raw :
                new String[] {
                    key.toPublicJWK().toJSONString(),
                    p384.toJSONString(),
                    noKid.toJSONString(),
                    "{not-json"
                }) {
            assertThatThrownBy(
                            () -> new AccessTokenService(properties(true, raw, "", false), CLOCK))
                    .isInstanceOf(IllegalStateException.class)
                    .satisfies(error -> assertThat(error.getMessage()).doesNotContain(raw));
        }
    }

    @Test
    @DisplayName("환경변수의 JWK로 서명하고 kid를 헤더에 넣는다")
    void signsWithConfiguredKey() throws Exception {
        ECKey key = newKey("snowthing-20261209");
        AccessTokenService service = service(key, "");

        String token = service.issue("member-1", "family-1", NOW.minusSeconds(5));

        assertThat(SignedJWT.parse(token).getHeader().getKeyID()).isEqualTo("snowthing-20261209");
        AccessTokenClaims claims = service.verify(token).orElseThrow();
        assertThat(claims.publicId()).isEqualTo("member-1");
        assertThat(claims.sessionId()).isEqualTo("family-1");
        assertThat(claims.authTime()).isEqualTo(NOW.minusSeconds(5));
        assertThat(claims.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    @DisplayName("키 교체: 검증 키 목록에 옛 공개키가 있으면 옛 키로 서명한 토큰도 받고, 빠지면 거절한다")
    void keyRotation() throws Exception {
        ECKey oldKey = newKey("old");
        ECKey newKey = newKey("new");
        String oldToken = service(oldKey, "").issue("member-1", "family-1", NOW);
        String oldPublic = new JWKSet(oldKey.toPublicJWK()).toString();

        assertThat(service(newKey, oldPublic).verify(oldToken)).isPresent();
        assertThat(service(newKey, "").verify(oldToken)).isEmpty();
    }

    @Test
    @DisplayName("검증 키 목록에 개인키를 넣으면 기동이 실패한다")
    void verificationKeysMustBePublic() throws Exception {
        String withPrivate = new JWKSet(newKey("old")).toString(false);

        assertThatThrownBy(() -> service(newKey("new"), withPrivate))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("발급자, 대상, kid, 수명이 맞지 않거나 미래에 발급된 토큰은 거절한다")
    void rejectsClaimMismatches() throws Exception {
        ECKey key = newKey("k1");
        AccessTokenService service = service(key, "");

        assertThat(service.verify(sign(key, claims(NOW)))).isPresent();
        assertThat(
                        service.verify(
                                sign(
                                        key,
                                        new JWTClaimsSet.Builder(claims(NOW))
                                                .issuer("other")
                                                .build())))
                .isEmpty();
        assertThat(
                        service.verify(
                                sign(
                                        key,
                                        new JWTClaimsSet.Builder(claims(NOW))
                                                .audience("other")
                                                .build())))
                .isEmpty();
        assertThat(
                        service.verify(
                                sign(
                                        key,
                                        new JWTClaimsSet.Builder(claims(NOW))
                                                .expirationTime(
                                                        Date.from(NOW.plus(Duration.ofHours(1))))
                                                .build())))
                .isEmpty();
        assertThat(service.verify(sign(key, claims(NOW.plus(Duration.ofMinutes(5)))))).isEmpty();
        // kid 없는 토큰
        SignedJWT noKid = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims(NOW));
        noKid.sign(new ECDSASigner(key));
        assertThat(service.verify(noKid.serialize())).isEmpty();
        // typ 헤더가 JWT가 아닌 토큰(다른 용도 JWS와 섞이지 않게)
        SignedJWT otherType =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256)
                                .keyID(key.getKeyID())
                                .type(new JOSEObjectType("at+jwt"))
                                .build(),
                        claims(NOW));
        otherType.sign(new ECDSASigner(key));
        assertThat(service.verify(otherType.serialize())).isEmpty();
        // sid가 없는 토큰
        assertThat(
                        service.verify(
                                sign(
                                        key,
                                        new JWTClaimsSet.Builder(claims(NOW))
                                                .claim("sid", null)
                                                .build())))
                .isEmpty();
    }

    @Test
    @DisplayName("만료된 토큰은 verify가 거절하고, readIgnoringExpiry는 서명이 맞을 때만 sid를 읽어 준다")
    void readIgnoringExpiryOnlySkipsExpiry() throws Exception {
        ECKey key = newKey("k1");
        AccessTokenService service = service(key, "");
        String expired = sign(key, claims(NOW.minus(Duration.ofMinutes(20))));

        assertThat(service.verify(expired)).isEmpty();
        assertThat(service.readIgnoringExpiry(expired).orElseThrow().sessionId())
                .isEqualTo("family-1");
        // 서명이 틀리면 만료 여부와 상관없이 읽지 않는다.
        String forgedExpired = sign(newKey("k1"), claims(NOW.minus(Duration.ofMinutes(20))));
        assertThat(service.readIgnoringExpiry(forgedExpired)).isEmpty();
        // 대상이 다르면 읽지 않는다.
        String otherAudience =
                sign(
                        key,
                        new JWTClaimsSet.Builder(claims(NOW.minus(Duration.ofMinutes(20))))
                                .audience("other")
                                .build());
        assertThat(service.readIgnoringExpiry(otherAudience)).isEmpty();
    }

    private static AccessTokenService service(ECKey key, String verificationJwks) {
        return new AccessTokenService(
                properties(true, key.toJSONString(), verificationJwks, false), CLOCK);
    }

    private static ECKey newKey(String kid) throws Exception {
        return new ECKeyGenerator(Curve.P_256).keyID(kid).generate();
    }

    private static JWTClaimsSet claims(Instant issuedAt) {
        return new JWTClaimsSet.Builder()
                .issuer("snowthing")
                .audience("snowthing-api")
                .subject("member-1")
                .claim("sid", "family-1")
                .claim("auth_time", issuedAt.getEpochSecond())
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(issuedAt.plus(Duration.ofMinutes(15))))
                .jwtID("jti-1")
                .build();
    }

    private static String sign(ECKey key, JWTClaimsSet claims) throws Exception {
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256)
                                .keyID(key.getKeyID())
                                .type(JOSEObjectType.JWT)
                                .build(),
                        claims);
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    private static TokenAuthProperties properties(
            boolean enabled, String signingJwk, String verificationJwks, boolean ephemeral) {
        return new TokenAuthProperties(
                enabled,
                signingJwk,
                verificationJwks,
                ephemeral,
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
