package com.ikae.snowthing.point.lookup;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import tools.jackson.databind.json.JsonMapper;

/** 테스트에서 백엔드 발급기와 같은 모양의 토큰을 만들고, 일부 값을 바꿔 거절되는지 본다. */
final class TestTokens {

    static final String SECRET = "ika-132-point-test-secret-0123456789abcdef";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private TestTokens() {}

    static Map<String, Object> header() {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "HS256");
        header.put("typ", "JWT");
        return header;
    }

    static Map<String, Object> claims(String memberId, long issuedAt) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", "snowthing-backend");
        claims.put("aud", "snowthing-point");
        claims.put("sub", memberId);
        claims.put("iat", issuedAt);
        claims.put("exp", issuedAt + 60);
        claims.put("jti", "test-jti");
        claims.put("scopes", List.of("points:read"));
        return claims;
    }

    /** 주간 랭킹 조회 토큰(IKA-232). sub는 회원 번호가 아니라 "rankings"다. */
    static Map<String, Object> rankingClaims(long issuedAt) {
        Map<String, Object> claims = claims("rankings", issuedAt);
        claims.put("scopes", List.of("rankings:read"));
        return claims;
    }

    static String validRankings(long issuedAt) {
        return sign(SECRET, header(), rankingClaims(issuedAt));
    }

    static String valid(String memberId, long issuedAt) {
        return sign(SECRET, header(), claims(memberId, issuedAt));
    }

    static String sign(String secret, Map<String, Object> header, Map<String, Object> claims) {
        String unsigned = encode(header) + "." + encode(claims);
        return unsigned + "." + ENCODER.encodeToString(hmac(secret, unsigned));
    }

    static String encode(Map<String, Object> value) {
        return ENCODER.encodeToString(JSON.writeValueAsBytes(value));
    }

    private static byte[] hmac(String secret, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
