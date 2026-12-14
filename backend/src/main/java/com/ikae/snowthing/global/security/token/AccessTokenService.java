package com.ikae.snowthing.global.security.token;

import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;

import lombok.extern.slf4j.Slf4j;

/**
 * 사용자 액세스 토큰(JWT, ES256)을 만들고 검증한다(IKA-134). 서버에 저장하지 않는다.
 *
 * <p>spring-security-oauth2-jose의 {@link NimbusJwtEncoder}, {@link NimbusJwtDecoder}를 쓴다. 허용 알고리즘을
 * ES256 하나로 고정해 {@code alg: none}과 알고리즘 혼동(HS256으로 바꾼 토큰)을 막고, 헤더의 {@code kid}로 공개키를 고른다. 모르는
 * {@code kid}면 맞는 키가 없어 거절된다. 만료와 발급 시각은 Spring의 {@link JwtTimestampValidator}가 앱 {@link Clock}으로
 * 잰다.
 *
 * <p>클레임은 iss, aud, sub(회원 공개 ID), iat, exp, jti, sid(리프레시 family id), auth_time만 둔다(설계 02_token.md
 * 2장). 이메일, 권한, 닉네임은 넣지 않는다. Payload는 암호화가 아니라 누구나 읽을 수 있고, 필터가 공개 ID로 회원을 DB에서 다시 읽으므로 필요 없다.
 */
@Slf4j
@Component
public class AccessTokenService {

    static final String SESSION_ID_CLAIM = "sid";
    static final String AUTH_TIME_CLAIM = "auth_time";
    // IKA-138 point-service가 자기 스키마(회원 내부 id 기준)에서 잔액을 읽는 데 쓴다. 공개 ID와 내부 id 매핑이 point-service에
    // 없어서다.
    static final String MEMBER_ID_CLAIM = "mid";
    private static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    private final TokenAuthProperties properties;
    private final Clock clock;
    private final ECKey signingKey;
    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final NimbusJwtDecoder ignoringExpiryDecoder;

    public AccessTokenService(TokenAuthProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        if (!properties.enabled()) {
            this.signingKey = null;
            this.encoder = null;
            this.decoder = null;
            this.ignoringExpiryDecoder = null;
            return;
        }
        this.signingKey = loadSigningKey(properties);
        this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signingKey)));
        JWKSet verificationKeys = verificationKeys(properties, signingKey);
        this.decoder = buildDecoder(verificationKeys, true);
        this.ignoringExpiryDecoder = buildDecoder(verificationKeys, false);
    }

    public boolean isEnabled() {
        return properties.enabled();
    }

    /** 지금 시각으로 새 액세스 토큰을 만든다. authTime은 비밀번호나 소셜로 마지막에 직접 인증한 시각, sessionId는 리프레시 family id다. */
    public String issue(String publicId, String sessionId, Instant authTime) {
        return issue(publicId, null, sessionId, authTime);
    }

    /** memberId는 회원 내부 id(mid 클레임). point-service가 쓴다. null이면 넣지 않는다. */
    public String issue(String publicId, Long memberId, String sessionId, Instant authTime) {
        return issueAt(publicId, memberId, sessionId, authTime, clock.instant());
    }

    String issueAt(String publicId, String sessionId, Instant authTime, Instant issuedAt) {
        return issueAt(publicId, null, sessionId, authTime, issuedAt);
    }

    String issueAt(
            String publicId, Long memberId, String sessionId, Instant authTime, Instant issuedAt) {
        requireEnabled();
        JwtClaimsSet.Builder builder =
                JwtClaimsSet.builder()
                        .issuer(properties.issuer())
                        .audience(List.of(properties.audience()))
                        .subject(publicId)
                        .issuedAt(issuedAt)
                        .expiresAt(issuedAt.plus(properties.accessTokenTtl()))
                        .id(UUID.randomUUID().toString())
                        .claim(SESSION_ID_CLAIM, sessionId)
                        .claim(AUTH_TIME_CLAIM, authTime.getEpochSecond());
        if (memberId != null) {
            builder.claim(MEMBER_ID_CLAIM, memberId);
        }
        JwtClaimsSet claims = builder.build();
        JwsHeader header =
                JwsHeader.with(SignatureAlgorithm.ES256)
                        .keyId(signingKey.getKeyID())
                        .type(JOSEObjectType.JWT.getType())
                        .build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /**
     * 서명, kid, iss, aud, 필수 클레임, 만료를 모두 검사한다. 실패하면 이유와 상관없이 비어 있는 값을 돌려준다. 호출한 쪽은 토큰이 없는 요청처럼 다룬다.
     * 토큰 값은 로그에 남기지 않는다.
     */
    public Optional<AccessTokenClaims> verify(String token) {
        return decode(decoder, token);
    }

    /**
     * 만료만 건너뛰고 나머지(서명, kid, iss, aud, 필수 클레임)는 모두 검사한다. 인증에는 쓰지 않는다. 로그아웃이 만료된 토큰에서 sid를 읽거나, 만료와
     * 위조를 구분해 401 코드를 고르거나, 세션 사용자에게 이미 토큰을 줬는지 볼 때 쓴다.
     */
    public Optional<AccessTokenClaims> readIgnoringExpiry(String token) {
        return decode(ignoringExpiryDecoder, token);
    }

    private Optional<AccessTokenClaims> decode(NimbusJwtDecoder target, String token) {
        if (!properties.enabled() || token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            // kid가 없으면 Nimbus는 등록된 아무 키와 맞춰 본다. 키를 늘 kid로 고르게 kid 없는 토큰은 받지 않는다.
            if (JWSObject.parse(token).getHeader().getKeyID() == null) {
                return Optional.empty();
            }
            Jwt jwt = target.decode(token);
            return Optional.of(
                    new AccessTokenClaims(
                            jwt.getSubject(),
                            jwt.getClaimAsString(SESSION_ID_CLAIM),
                            Instant.ofEpochSecond(
                                    ((Number) jwt.getClaim(AUTH_TIME_CLAIM)).longValue()),
                            jwt.getIssuedAt(),
                            jwt.getExpiresAt(),
                            jwt.getId()));
        } catch (ParseException | JwtException | ClassCastException exception) {
            log.debug("액세스 토큰 거절: {}", exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private NimbusJwtDecoder buildDecoder(JWKSet keys, boolean checkExpiry) {
        NimbusJwtDecoder built =
                NimbusJwtDecoder.withJwkSource(new ImmutableJWKSet<>(keys))
                        .jwsAlgorithm(SignatureAlgorithm.ES256)
                        .jwtProcessorCustomizer(
                                processor -> {
                                    processor.setJWSTypeVerifier(
                                            new DefaultJOSEObjectTypeVerifier<>(
                                                    JOSEObjectType.JWT));
                                    // 시각 검사는 아래 Spring 검증기(앱 Clock)가 한다. Nimbus의 시스템 시계 검사는 끈다.
                                    processor.setJWTClaimsSetVerifier((claims, context) -> {});
                                })
                        .build();
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(new JwtIssuerValidator(properties.issuer()));
        validators.add(this::validateAudienceAndClaims);
        if (checkExpiry) {
            JwtTimestampValidator timestamps = new JwtTimestampValidator(CLOCK_SKEW);
            timestamps.setClock(clock);
            validators.add(timestamps);
        }
        built.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return built;
    }

    private OAuth2TokenValidatorResult validateAudienceAndClaims(Jwt jwt) {
        List<String> audience = jwt.getAudience();
        if (audience == null || !audience.contains(properties.audience())) {
            return invalid("audience");
        }
        if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            return invalid("subject");
        }
        if (jwt.getId() == null
                || jwt.getClaimAsString(SESSION_ID_CLAIM) == null
                || !(jwt.getClaim(AUTH_TIME_CLAIM) instanceof Number)) {
            return invalid("required claim");
        }
        Instant issuedAt = jwt.getIssuedAt();
        Instant expiresAt = jwt.getExpiresAt();
        if (issuedAt == null || expiresAt == null) {
            return invalid("time claim");
        }
        if (issuedAt.isAfter(clock.instant().plus(CLOCK_SKEW))) {
            return invalid("issued in future");
        }
        // 서명 키가 털리지 않는 한 생길 수 없지만, 수명을 설정보다 길게 만든 토큰은 받지 않는다.
        if (Duration.between(issuedAt, expiresAt).compareTo(properties.accessTokenTtl()) > 0) {
            return invalid("lifetime");
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static OAuth2TokenValidatorResult invalid(String reason) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", reason, null));
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new IllegalStateException("토큰 인증이 꺼져 있습니다.");
        }
    }

    private static ECKey loadSigningKey(TokenAuthProperties properties) {
        String raw = properties.signingJwk();
        if (raw == null || raw.isBlank()) {
            if (!properties.allowEphemeralKey()) {
                throw new IllegalStateException(
                        "SNOWTHING_TOKEN_AUTH_ENABLED=true인데 SNOWTHING_TOKEN_SIGNING_JWK가 없습니다. "
                                + "scripts/generate-token-signing-key.cjs로 만든 키를 넣으세요.");
            }
            try {
                ECKey generated =
                        new ECKeyGenerator(Curve.P_256)
                                .keyID("ephemeral-" + UUID.randomUUID())
                                .generate();
                log.warn("토큰 서명 키가 없어 임시 키를 만들었습니다. 재시작하면 발급한 토큰이 모두 무효가 됩니다(로컬, 테스트 전용).");
                return generated;
            } catch (JOSEException exception) {
                throw new IllegalStateException("임시 토큰 서명 키를 만들 수 없습니다.", exception);
            }
        }
        ECKey key;
        try {
            key = ECKey.parse(raw.trim());
        } catch (ParseException exception) {
            // 원문에 비밀값이 있으므로 예외 메시지에 값을 싣지 않는다.
            throw new IllegalStateException("SNOWTHING_TOKEN_SIGNING_JWK를 EC JWK로 읽을 수 없습니다.");
        }
        if (!key.isPrivate() || !Curve.P_256.equals(key.getCurve())) {
            throw new IllegalStateException("SNOWTHING_TOKEN_SIGNING_JWK는 P-256 개인키여야 합니다.");
        }
        if (key.getKeyID() == null || key.getKeyID().isBlank()) {
            throw new IllegalStateException("SNOWTHING_TOKEN_SIGNING_JWK에 kid가 없습니다.");
        }
        return key;
    }

    private static JWKSet verificationKeys(TokenAuthProperties properties, ECKey signingKey) {
        List<JWK> keys = new ArrayList<>();
        keys.add(signingKey.toPublicJWK());
        String raw = properties.verificationJwks();
        if (raw != null && !raw.isBlank()) {
            JWKSet extra;
            try {
                extra = JWKSet.parse(raw.trim());
            } catch (ParseException exception) {
                throw new IllegalStateException(
                        "SNOWTHING_TOKEN_VERIFICATION_JWKS를 JWK Set으로 읽을 수 없습니다.");
            }
            for (JWK jwk : extra.getKeys()) {
                if (!(jwk instanceof ECKey ecKey)
                        || jwk.isPrivate()
                        || !Curve.P_256.equals(ecKey.getCurve())) {
                    throw new IllegalStateException(
                            "SNOWTHING_TOKEN_VERIFICATION_JWKS에는 P-256 공개키만 넣습니다.");
                }
                if (ecKey.getKeyID() == null || ecKey.getKeyID().isBlank()) {
                    throw new IllegalStateException(
                            "SNOWTHING_TOKEN_VERIFICATION_JWKS의 키마다 kid가 있어야 합니다.");
                }
                if (ecKey.getKeyID().equals(signingKey.getKeyID())) {
                    continue;
                }
                keys.add(ecKey);
            }
        }
        return new JWKSet(keys);
    }
}
