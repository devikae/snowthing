package com.ikae.snowthing.point.me;

import java.text.ParseException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.DefaultJOSEObjectTypeVerifier;
import com.nimbusds.jose.proc.SecurityContext;

/**
 * 백엔드가 발급한 사용자 액세스 토큰을 공개키로만 검증한다(IKA-138, 설계 02_token.md "point-service 공개키 직접 검증").
 *
 * <ul>
 *   <li>ES256만 받는다. kid가 없거나 목록에 없는 kid, 다른 알고리즘(none, HS256)은 거절한다.
 *   <li>iss, aud, exp(시계 오차 30초)를 검사한다. 개인키가 없으므로 point-service는 토큰을 만들 수 없다.
 *   <li>정지 여부는 모른다(메인 DB를 읽지 않음). 읽기 전용 잔액 조회라 액세스 수명(15분)만큼 늦게 막혀도 피해가 작다고 설계에서 받아들였다.
 * </ul>
 */
@Component
public class UserTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(UserTokenVerifier.class);
    private static final Duration CLOCK_SKEW = Duration.ofSeconds(30);
    static final String MEMBER_ID_CLAIM = "mid";

    private final NimbusJwtDecoder decoder;
    private final NimbusJwtDecoder ignoringExpiryDecoder;

    public UserTokenVerifier(
            @Value("${snowthing.point.user-token.jwks:}") String jwks,
            @Value("${snowthing.point.user-token.issuer:snowthing}") String issuer,
            @Value("${snowthing.point.user-token.audience:snowthing-api}") String audience) {
        JWKSet keys = parse(jwks);
        if (keys == null) {
            log.warn("사용자 토큰 공개키가 없어 /api/v1/points/me는 늘 401이다");
            this.decoder = null;
            this.ignoringExpiryDecoder = null;
            return;
        }
        this.decoder = build(keys, issuer, audience, true);
        this.ignoringExpiryDecoder = build(keys, issuer, audience, false);
    }

    /** 검증에 성공하면 회원 내부 id(mid). 실패하면 이유와 상관없이 비어 있다. */
    public Optional<Long> verify(String token) {
        return decode(decoder, token);
    }

    /**
     * 우리가 발급한 진짜 토큰인데 지금은 못 쓰는지. 만료됐거나, 배포 전에 받아 mid가 없는 경우다. 둘 다 재발급하면 풀리므로 401 코드를 AUTH_022로 골라
     * 프론트가 재발급하게 한다.
     */
    public boolean needsRefresh(String token) {
        return verify(token).isEmpty() && genuine(ignoringExpiryDecoder, token);
    }

    private static boolean genuine(NimbusJwtDecoder target, String token) {
        if (target == null || token == null || token.isBlank()) {
            return false;
        }
        try {
            if (JWSObject.parse(token).getHeader().getKeyID() == null) {
                return false;
            }
            target.decode(token);
            return true;
        } catch (ParseException | JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    private static Optional<Long> decode(NimbusJwtDecoder target, String token) {
        if (target == null || token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            // kid가 없으면 Nimbus는 등록된 아무 키와 맞춰 본다. 백엔드와 같이 kid 없는 토큰은 받지 않는다.
            if (JWSObject.parse(token).getHeader().getKeyID() == null) {
                return Optional.empty();
            }
            Jwt jwt = target.decode(token);
            Object memberId = jwt.getClaim(MEMBER_ID_CLAIM);
            if (memberId instanceof Number number && number.longValue() > 0) {
                return Optional.of(number.longValue());
            }
            return Optional.empty();
        } catch (ParseException | JwtException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private static NimbusJwtDecoder build(
            JWKSet keys, String issuer, String audience, boolean checkExpiry) {
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withJwkSource(new ImmutableJWKSet<SecurityContext>(keys))
                        .jwsAlgorithm(SignatureAlgorithm.ES256)
                        // 백엔드와 같이 헤더 typ=JWT만 받는다. 같은 키로 다른 종류의 토큰을 내게 되어도 섞이지 않는다.
                        .jwtProcessorCustomizer(
                                processor ->
                                        processor.setJWSTypeVerifier(
                                                new DefaultJOSEObjectTypeVerifier<>(
                                                        JOSEObjectType.JWT)))
                        .build();
        OAuth2TokenValidator<Jwt> audienceValidator =
                new JwtClaimValidator<List<String>>(
                        "aud", aud -> aud != null && aud.contains(audience));
        OAuth2TokenValidator<Jwt> issuerValidator = new JwtIssuerValidator(issuer);
        decoder.setJwtValidator(
                checkExpiry
                        ? new DelegatingOAuth2TokenValidator<>(
                                new JwtTimestampValidator(CLOCK_SKEW),
                                issuerValidator,
                                audienceValidator)
                        : new DelegatingOAuth2TokenValidator<>(issuerValidator, audienceValidator));
        return decoder;
    }

    private static JWKSet parse(String jwks) {
        if (jwks == null || jwks.isBlank()) {
            return null;
        }
        try {
            JWKSet parsed = JWKSet.parse(jwks);
            // 비밀값이 섞여 들어오면 기동을 막는다. 여기는 공개키만 둔다.
            if (parsed.getKeys().stream().anyMatch(key -> key.isPrivate())) {
                throw new IllegalStateException("point-service 사용자 토큰 키에 개인키가 들어 있다");
            }
            return parsed;
        } catch (ParseException exception) {
            throw new IllegalStateException("point-service 사용자 토큰 공개키 JWK Set을 읽지 못했다", exception);
        }
    }
}
