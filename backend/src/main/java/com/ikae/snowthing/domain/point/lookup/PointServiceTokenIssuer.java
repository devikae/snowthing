package com.ikae.snowthing.domain.point.lookup;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 포인트 서비스 조회에 붙이는 단기 서명 토큰(설계 01_point_sqs.md 4장). 형식은 BotDelegationTokenService와 같은 HS256 JWT이고
 * 다음만 다르다.
 *
 * <ul>
 *   <li>aud는 snowthing-point, scopes는 points:read다. 봇 토큰을 들이밀어도 aud와 서명에서 걸린다.
 *   <li>sub는 회원 memberId다. 포인트 서비스는 내부 ID만 알고, 경로의 memberId와 sub가 같아야 통과시킨다.
 *   <li>비밀값을 봇과 나눠 쓰지 않는다. 하나가 새어도 다른 쪽은 안전하다.
 * </ul>
 *
 * <p>주간 랭킹 조회(IKA-232)는 다른 토큰을 쓴다. sub는 rankings, scopes는 rankings:read다. 랭킹은 여러 회원을 한 번에 읽으므로 회원
 * 하나에 묶이지 않는다. 회원 잔액 경로에 이 토큰을 내밀면 범위와 sub가 맞지 않아 걸리고, 그 반대도 마찬가지다.
 *
 * <p>검증 코드는 point-service의 ServiceTokenVerifier에 있다. 공유 모듈 없이 두 테스트에 같은 고정 토큰 문자열을 넣어 형식을 맞춘다.
 */
@Component
public class PointServiceTokenIssuer {

    static final String ISSUER = "snowthing-backend";
    static final String AUDIENCE = "snowthing-point";
    static final String READ_SCOPE = "points:read";
    static final String RANKINGS_SCOPE = "rankings:read";
    static final String RANKINGS_SUBJECT = "rankings";
    // 요청마다 새로 발급하므로 길 필요가 없다. 새어도 그 회원의 잔액을 60초 동안만 읽을 수 있다.
    static final Duration TTL = Duration.ofSeconds(60);
    private static final int MINIMUM_SECRET_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final byte[] secret;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Supplier<String> jtiSupplier;

    @Autowired
    public PointServiceTokenIssuer(PointLookupProperties properties, ObjectMapper objectMapper) {
        this(
                properties.tokenSecret(),
                objectMapper,
                Clock.systemUTC(),
                () -> UUID.randomUUID().toString());
    }

    PointServiceTokenIssuer(
            String secret, ObjectMapper objectMapper, Clock clock, Supplier<String> jtiSupplier) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        // 짧은 비밀값으로 서명하느니 조회를 끈다. 기동은 막지 않는다(조회가 없어도 나머지 기능은 돈다).
        this.secret = bytes.length >= MINIMUM_SECRET_BYTES ? bytes : null;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.jtiSupplier = jtiSupplier;
    }

    public boolean isConfigured() {
        return secret != null;
    }

    public String issue(long memberId) {
        return issue(String.valueOf(memberId), READ_SCOPE);
    }

    /** 주간 랭킹 조회용 토큰. 수명과 서명 방식은 잔액 조회 토큰과 같다. */
    public String issueRankingRead() {
        return issue(RANKINGS_SUBJECT, RANKINGS_SCOPE);
    }

    private String issue(String subject, String scope) {
        if (secret == null) {
            throw new IllegalStateException("point service token secret is not configured");
        }
        Instant issuedAt = clock.instant();
        // 직렬화 순서를 고정해야 계약 테스트의 고정 문자열과 맞는다.
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "HS256");
        header.put("typ", "JWT");
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", ISSUER);
        claims.put("aud", AUDIENCE);
        claims.put("sub", subject);
        claims.put("iat", issuedAt.getEpochSecond());
        claims.put("exp", issuedAt.plus(TTL).getEpochSecond());
        claims.put("jti", jtiSupplier.get());
        claims.put("scopes", List.of(scope));
        try {
            String unsigned = encodeJson(header) + "." + encodeJson(claims);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] signature = mac.doFinal(unsigned.getBytes(StandardCharsets.UTF_8));
            return unsigned + "." + ENCODER.encodeToString(signature);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to sign point service token", exception);
        }
    }

    private String encodeJson(Map<String, Object> value) throws Exception {
        return ENCODER.encodeToString(objectMapper.writeValueAsBytes(value));
    }
}
