package com.ikae.snowthing.point.me;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;

/** 사용자 토큰으로 내 잔액 조회(IKA-138). 백엔드 서명 키를 흉내 낸 키 쌍의 공개키만 point-service에 준다. */
@SpringBootTest
@AutoConfigureMockMvc
class MyPointApiTest {

    private static final long MEMBER = 9_138_001L;
    private static final ECKey BACKEND_KEY = generate("snowthing-test");
    private static final ECKey OTHER_KEY = generate("snowthing-test");

    @DynamicPropertySource
    static void publicKeyOnly(DynamicPropertyRegistry registry) {
        registry.add(
                "snowthing.point.user-token.jwks",
                () -> new JWKSet(BACKEND_KEY.toPublicJWK()).toString());
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        cleanUp();
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql(
                        "INSERT INTO point_account (member_id, balance, created_at, updated_at)"
                                + " VALUES (?, 70, ?, ?)")
                .params(MEMBER, now, now)
                .update();
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM point_account WHERE member_id = ?").params(MEMBER).update();
    }

    private static ECKey generate(String kid) {
        try {
            return new ECKeyGenerator(Curve.P_256).keyID(kid).generate();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static JWTClaimsSet.Builder claims(Object memberId, Instant expiresAt) {
        return new JWTClaimsSet.Builder()
                .issuer("snowthing")
                .audience("snowthing-api")
                .subject("member-public-id")
                .claim("mid", memberId)
                .claim("sid", "family-1")
                .issueTime(Date.from(expiresAt.minusSeconds(900)))
                .expirationTime(Date.from(expiresAt));
    }

    private static String sign(ECKey key, String kid, JWTClaimsSet claims) throws Exception {
        JWSHeader.Builder header =
                new JWSHeader.Builder(JWSAlgorithm.ES256).type(JOSEObjectType.JWT);
        if (kid != null) {
            header.keyID(kid);
        }
        SignedJWT jwt = new SignedJWT(header.build(), claims);
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    private static String valid() throws Exception {
        return sign(
                BACKEND_KEY,
                BACKEND_KEY.getKeyID(),
                claims(MEMBER, Instant.now().plusSeconds(600)).build());
    }

    private ResultActions callWithCookie(String token) throws Exception {
        return mockMvc.perform(
                get("/api/v1/points/me").cookie(new Cookie("SNOWTHING_ACCESS", token)));
    }

    @Test
    @DisplayName("백엔드 키로 서명한 유효한 쿠키 토큰이면 mid의 잔액을 돌려주고 캐시하지 않는다")
    void validToken_ReturnsBalance() throws Exception {
        callWithCookie(valid())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(70))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    @DisplayName("쿠키가 없으면 401 AUTH_020")
    void noCookie_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/points/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_020"));
    }

    @Test
    @DisplayName("유효한 사용자 토큰이라도 Bearer 헤더로 오면 읽지 않아 401이다")
    void bearerUserToken_Rejected() throws Exception {
        mockMvc.perform(
                        get("/api/v1/points/me")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + valid()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_020"));
    }

    @Test
    @DisplayName("같은 kid라도 다른 키로 서명한 토큰(위조)은 401 AUTH_020")
    void otherKey_Unauthorized() throws Exception {
        String forged =
                sign(
                        OTHER_KEY,
                        BACKEND_KEY.getKeyID(),
                        claims(MEMBER, Instant.now().plusSeconds(600)).build());

        callWithCookie(forged)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_020"));
    }

    @Test
    @DisplayName("만료된 진짜 토큰은 401 AUTH_022로 재발급을 유도한다")
    void expired_TokenExpiredCode() throws Exception {
        String expired =
                sign(
                        BACKEND_KEY,
                        BACKEND_KEY.getKeyID(),
                        claims(MEMBER, Instant.now().minusSeconds(120)).build());

        callWithCookie(expired)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_022"));
    }

    @Test
    @DisplayName("kid가 없거나 모르는 kid, 서명 없는 토큰(alg none), HS256 토큰은 모두 401")
    void malformedOrConfusedAlgorithm_Unauthorized() throws Exception {
        JWTClaimsSet body = claims(MEMBER, Instant.now().plusSeconds(600)).build();
        String noKid = sign(BACKEND_KEY, null, body);
        String unknownKid = sign(BACKEND_KEY, "unknown-kid", body);
        String none = new PlainJWT(body).serialize();
        SignedJWT hs =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.HS256)
                                .keyID(BACKEND_KEY.getKeyID())
                                .build(),
                        body);
        hs.sign(new MACSigner(new byte[32]));

        for (String token : List.of(noKid, unknownKid, none, hs.serialize(), "garbage")) {
            callWithCookie(token)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTH_020"));
        }
    }

    @Test
    @DisplayName("배포 전에 받아 mid가 없는 진짜 토큰은 401 AUTH_022로 재발급을 유도한다")
    void genuineWithoutMemberId_RefreshCode() throws Exception {
        String old =
                sign(
                        BACKEND_KEY,
                        BACKEND_KEY.getKeyID(),
                        claims(null, Instant.now().plusSeconds(600)).build());

        callWithCookie(old)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_022"));
    }

    @Test
    @DisplayName("헤더 typ가 JWT가 아니거나 없으면 401 AUTH_020")
    void wrongOrMissingType_Unauthorized() throws Exception {
        JWTClaimsSet body = claims(MEMBER, Instant.now().plusSeconds(600)).build();
        for (JOSEObjectType type : new JOSEObjectType[] {new JOSEObjectType("at+jwt"), null}) {
            JWSHeader.Builder header =
                    new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(BACKEND_KEY.getKeyID());
            if (type != null) {
                header.type(type);
            }
            SignedJWT jwt = new SignedJWT(header.build(), body);
            jwt.sign(new ECDSASigner(BACKEND_KEY));

            callWithCookie(jwt.serialize())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTH_020"));
        }
    }

    @Test
    @DisplayName("iss나 aud가 다르면 401")
    void wrongIssuerOrAudience_Unauthorized() throws Exception {
        Instant exp = Instant.now().plusSeconds(600);
        String wrongIssuer =
                sign(
                        BACKEND_KEY,
                        BACKEND_KEY.getKeyID(),
                        claims(MEMBER, exp).issuer("evil").build());
        String wrongAudience =
                sign(
                        BACKEND_KEY,
                        BACKEND_KEY.getKeyID(),
                        claims(MEMBER, exp).audience("other-api").build());
        for (String token : List.of(wrongIssuer, wrongAudience)) {
            callWithCookie(token).andExpect(status().isUnauthorized());
        }
    }
}
