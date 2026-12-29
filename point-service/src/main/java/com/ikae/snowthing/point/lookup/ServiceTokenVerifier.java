package com.ikae.snowthing.point.lookup;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 백엔드가 포인트 조회에 붙이는 단기 서명 토큰을 검증한다(설계 01_point_sqs.md 4장).
 *
 * <p>형식은 백엔드 BotDelegationTokenService와 같은 HS256 JWT다. 발급 코드는 백엔드의 PointServiceTokenIssuer에 있고, 두
 * 앱은 같은 고정 토큰 문자열을 테스트에 넣어 형식을 맞춘다(계약 테스트). 비밀값은 봇 토큰과 나눠 쓰지 않는다.
 *
 * <p>비밀값이 없거나 32바이트보다 짧으면 기동은 하되 모든 토큰을 거절한다. 비밀값은 P10에서 Parameter Store에 넣으므로 그 전에 기동을 막으면 헬스체크와
 * 배포가 같이 멈춘다.
 */
@Component
public class ServiceTokenVerifier {

    static final String ISSUER = "snowthing-backend";
    static final String AUDIENCE = "snowthing-point";
    static final String READ_SCOPE = "points:read";

    /** 주간 랭킹 조회(IKA-232). 특정 회원이 아니라 랭킹 전체를 읽으므로 sub는 회원 번호가 아니라 이 고정 값이다. */
    static final String RANKINGS_SCOPE = "rankings:read";

    static final String RANKINGS_SUBJECT = "rankings";
    static final Duration MAX_LIFETIME = Duration.ofSeconds(60);
    static final long CLOCK_SKEW_SECONDS = 5L;
    private static final int MINIMUM_SECRET_BYTES = 32;
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Logger log = LoggerFactory.getLogger(ServiceTokenVerifier.class);

    private final byte[] secret;
    private final Clock clock;

    @Autowired
    public ServiceTokenVerifier(@Value("${snowthing.point.token-secret:}") String secret) {
        this(secret, Clock.systemUTC());
    }

    ServiceTokenVerifier(String secret, Clock clock) {
        byte[] bytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        this.secret = bytes.length >= MINIMUM_SECRET_BYTES ? bytes : null;
        this.clock = clock;
        if (this.secret == null) {
            log.warn(
                    "point token secret is missing or shorter than 32 bytes; internal API rejects all requests");
        }
    }

    /**
     * 토큰이 이 회원의 잔액을 읽을 수 있는지 본다. 거절 이유는 돌려주지 않는다. 이유를 응답에 담으면 토큰을 고쳐 가며 맞춰 볼 단서가 된다.
     *
     * @param token Authorization 헤더에서 Bearer 다음 부분
     * @param memberId 요청 경로의 회원 번호(문자열 그대로)
     */
    public boolean allows(String token, String memberId) {
        return verify(token, READ_SCOPE, memberId);
    }

    /**
     * 토큰이 주간 랭킹을 읽을 수 있는지 본다(IKA-232). scope는 rankings:read, sub는 "rankings"여야 한다. 잔액
     * 토큰(points:read, sub는 회원 번호)으로는 랭킹을 읽을 수 없고, 랭킹 토큰으로는 잔액을 읽을 수 없다(sub가 회원 번호와 같을 수 없다).
     */
    public boolean allowsRankings(String token) {
        return verify(token, RANKINGS_SCOPE, RANKINGS_SUBJECT);
    }

    /** 서명, 형식, 발급자, 대상, 수명은 모든 토큰에 같게 보고, scope와 sub만 호출마다 다르다. */
    private boolean verify(String token, String requiredScope, String expectedSubject) {
        if (secret == null || token == null || expectedSubject == null) {
            return false;
        }
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 3) {
                return false;
            }
            // 서명부터 본다. 서명이 맞지 않는 본문은 파싱하지 않는다. 비교는 길이만 같으면 같은 시간이 걸리는 isEqual로 한다.
            byte[] expected = sign(parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expected, DECODER.decode(parts[2]))) {
                return false;
            }
            Map<String, Object> header = decode(parts[0]);
            Map<String, Object> claims = decode(parts[1]);
            long now = clock.instant().getEpochSecond();
            long issuedAt = epochSecond(claims.get("iat"));
            long expiresAt = epochSecond(claims.get("exp"));
            return "HS256".equals(header.get("alg"))
                    && "JWT".equals(header.get("typ"))
                    && ISSUER.equals(claims.get("iss"))
                    && AUDIENCE.equals(claims.get("aud"))
                    && claims.get("scopes") instanceof List<?> scopes
                    && scopes.contains(requiredScope)
                    && expectedSubject.equals(claims.get("sub"))
                    && claims.get("jti") instanceof String jti
                    && !jti.isBlank()
                    && issuedAt > 0
                    && issuedAt <= now + CLOCK_SKEW_SECONDS
                    && expiresAt > now
                    && expiresAt > issuedAt
                    && expiresAt - issuedAt <= MAX_LIFETIME.toSeconds() + CLOCK_SKEW_SECONDS;
        } catch (RuntimeException | java.security.GeneralSecurityException exception) {
            // 잘못된 Base64, 깨진 JSON 등. 형식이 틀린 토큰은 위조와 똑같이 거절한다.
            return false;
        }
    }

    private Map<String, Object> decode(String part) {
        return JSON.readValue(DECODER.decode(part), new TypeReference<>() {});
    }

    private byte[] sign(String value) throws java.security.GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    }

    private static long epochSecond(Object value) {
        // 정수가 아닌 값(문자열, 소수)은 형식 위반으로 본다.
        return value instanceof Integer || value instanceof Long
                ? ((Number) value).longValue()
                : -1L;
    }
}
