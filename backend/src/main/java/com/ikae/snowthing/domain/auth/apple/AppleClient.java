package com.ikae.snowthing.domain.auth.apple;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.ikae.snowthing.domain.auth.oauth2.OAuthUserProfile;
import com.ikae.snowthing.domain.member.entity.SocialProvider;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;

/**
 * Sign in with Apple 연동(IKA-150).
 *
 * <ul>
 *   <li>인가: 이름, 이메일을 요청하므로 {@code response_mode=form_post}다. 콜백은 POST로 온다.
 *   <li>토큰: client_secret은 고정값이 아니라 .p8 키로 서명한 ES256 JWT다. 요청마다 5분짜리를 만든다.
 *   <li>id_token: Apple 공개키(JWKS)로 서명을 검증하고 iss, aud(Services ID), 만료를 확인한다. 이메일 가리기를 고른 사용자는
 *       {@code @privaterelay.appleid.com} 주소가 온다. Apple이 확인한 주소라 다른 이메일처럼 쓴다.
 *   <li>철회: 탈퇴, 연결 해제 때 저장해 둔 리프레시 토큰을 {@code /auth/revoke}로 철회한다(App Store 심사 5.1.1(v)).
 * </ul>
 */
@Slf4j
@Component
public class AppleClient {

    static final String ISSUER = "https://appleid.apple.com";
    private static final String AUTH_URL = "https://appleid.apple.com/auth/authorize";
    private static final String TOKEN_URL = "https://appleid.apple.com/auth/token";
    private static final String REVOKE_URL = "https://appleid.apple.com/auth/revoke";
    private static final String KEYS_URL = "https://appleid.apple.com/auth/keys";
    private static final Duration CLIENT_SECRET_TTL = Duration.ofMinutes(5);

    private final AppleProperties properties;
    private final RestClient restClient;
    private final Clock clock;
    private volatile JwtDecoder idTokenDecoder;
    private volatile JwtDecoder nativeIdTokenDecoder;

    @Autowired
    public AppleClient(AppleProperties properties, Clock clock) {
        this(properties, createRestClient(), clock, null, null);
    }

    AppleClient(
            AppleProperties properties,
            RestClient restClient,
            Clock clock,
            JwtDecoder idTokenDecoder,
            JwtDecoder nativeIdTokenDecoder) {
        this.properties = properties;
        this.restClient = restClient;
        this.clock = clock;
        this.idTokenDecoder = idTokenDecoder;
        this.nativeIdTokenDecoder = nativeIdTokenDecoder;
    }

    private static RestClient createRestClient() {
        JdkClientHttpRequestFactory factory =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(4));
        return RestClient.builder().requestFactory(factory).build();
    }

    public boolean isNativeConfigured() {
        return properties != null && properties.isNativeConfigured();
    }

    public boolean isConfigured() {
        return properties != null && properties.isConfigured();
    }

    public URI authorizationUri(String state) {
        requireConfigured();
        return UriComponentsBuilder.fromUriString(AUTH_URL)
                .queryParam("response_type", "code")
                .queryParam("response_mode", "form_post")
                .queryParam("client_id", properties.clientId())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("scope", "name email")
                .queryParam("state", state)
                .encode()
                .build()
                .toUri();
    }

    /**
     * 인가 코드를 토큰으로 바꾸고 id_token을 검증해 프로필을 만든다.
     *
     * @param name 처음 로그인 때만 폼으로 오는 이름. 없으면 null
     */
    public OAuthUserProfile fetchProfile(String code, String name) {
        requireConfigured();
        if (code == null || code.isBlank()) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        JsonNode response;
        try {
            response = requestToken(properties.clientId(), code, properties.redirectUri());
        } catch (RestClientException exception) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED, exception);
        }
        String idToken = response == null ? "" : response.path("id_token").asText("");
        if (idToken.isBlank()) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        Jwt jwt = decode(decoder(), idToken);
        String refreshToken = blankToNull(response.path("refresh_token").asText(null));
        return toProfile(jwt, name, storedToken(properties.clientId(), refreshToken));
    }

    /**
     * iOS 네이티브 로그인(expo-apple-authentication)의 identity token을 검증한다. aud는 번들 ID다.
     *
     * <p>nonce: 앱은 원본 nonce의 SHA-256 hex를 Apple에 넘기고 서버에는 원본을 보낸다. 토큰 안의 nonce가 SHA-256(원본)의 hex일
     * 때만 통과한다. 토큰에 적힌 값을 그대로 보내는 재사용은 통과하지 못한다.
     *
     * <p>authorizationCode가 있으면 탈퇴 때 철회할 리프레시 토큰으로 바꾼다. 없거나 실패하면 토큰 없이 로그인시킨다(WARN).
     */
    public OAuthUserProfile verifyNative(
            String identityToken, String rawNonce, String authorizationCode, String fullName) {
        if (!isNativeConfigured()) {
            throw new CustomException(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED);
        }
        if (identityToken == null
                || identityToken.isBlank()
                || rawNonce == null
                || rawNonce.isBlank()) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        Jwt jwt = decode(nativeDecoder(), identityToken);
        String tokenNonce = jwt.getClaimAsString("nonce");
        if (tokenNonce == null
                || !MessageDigest.isEqual(
                        tokenNonce.getBytes(StandardCharsets.US_ASCII),
                        sha256Hex(rawNonce).getBytes(StandardCharsets.US_ASCII))) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        String refreshToken = null;
        if (authorizationCode != null && !authorizationCode.isBlank()) {
            try {
                JsonNode response = requestToken(properties.bundleId(), authorizationCode, null);
                refreshToken = sameSubjectRefreshToken(response, jwt.getSubject());
            } catch (RestClientException | CustomException exception) {
                log.warn("Apple 네이티브 인가 코드 교환 실패: {}", exception.getClass().getSimpleName());
            }
        }
        return toProfile(
                jwt,
                AppleUserName.clean(fullName),
                storedToken(properties.bundleId(), refreshToken));
    }

    /**
     * 인가 코드로 받은 응답의 id_token이 identity token과 같은 사용자일 때만 리프레시 토큰을 쓴다. 서로 다른 로그인의 값이 섞이면 다른 사람의 토큰을
     * 이 계정에 저장하게 되므로 버린다(로그인 자체는 identity token으로 이미 확인됨).
     */
    private String sameSubjectRefreshToken(JsonNode response, String subject) {
        if (response == null) {
            return null;
        }
        String idToken = response.path("id_token").asText("");
        if (idToken.isBlank() || !subject.equals(decode(nativeDecoder(), idToken).getSubject())) {
            log.warn("Apple 네이티브 인가 코드의 사용자가 identity token과 달라 철회용 토큰을 버림");
            return null;
        }
        return blankToNull(response.path("refresh_token").asText(null));
    }

    private JsonNode requestToken(String clientId, String code, String redirectUri) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret(clientId));
        if (redirectUri != null) {
            form.add("redirect_uri", redirectUri);
        }
        form.add("code", code);
        return restClient
                .post()
                .uri(TOKEN_URL)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode.class);
    }

    private static Jwt decode(JwtDecoder decoder, String token) {
        try {
            return decoder.decode(token);
        } catch (JwtException exception) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED, exception);
        }
    }

    private static OAuthUserProfile toProfile(Jwt jwt, String name, String storedToken) {
        String sub = jwt.getSubject();
        if (sub == null || sub.isBlank()) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        String email = blankToNull(jwt.getClaimAsString("email"));
        boolean emailVerified = isTrue(jwt.getClaims().get("email_verified"));
        return new OAuthUserProfile(
                SocialProvider.APPLE,
                sub.trim(),
                email,
                email != null && emailVerified,
                blankToNull(name),
                storedToken);
    }

    /**
     * 철회는 토큰을 받은 client_id(웹 Services ID 또는 앱 번들 ID)로 해야 해서 함께 저장한다. 형식 {@code {clientId}
     * {refreshToken}}.
     */
    static String storedToken(String clientId, String refreshToken) {
        return refreshToken == null ? null : clientId + " " + refreshToken;
    }

    static String sha256Hex(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** 저장해 둔 값({@code {clientId} {refreshToken}})으로 철회한다. 실패하면 false다. 탈퇴를 막지 않도록 예외를 던지지 않는다. */
    public boolean revoke(String storedToken) {
        int space = storedToken == null ? -1 : storedToken.indexOf(' ');
        if (space <= 0
                || properties == null
                || !properties.isNativeConfigured() && !isConfigured()) {
            return false;
        }
        String clientId = storedToken.substring(0, space);
        String refreshToken = storedToken.substring(space + 1);
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("client_id", clientId);
            // 키가 깨져 있어도 예외 대신 false를 돌려준다.
            form.add("client_secret", clientSecret(clientId));
            form.add("token", refreshToken);
            form.add("token_type_hint", "refresh_token");
            restClient
                    .post()
                    .uri(REVOKE_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientException | CustomException exception) {
            log.warn("Apple 토큰 철회 실패: {}", exception.getClass().getSimpleName());
            return false;
        }
    }

    String clientSecret(String clientId) {
        Instant now = clock.instant();
        JWTClaimsSet claims =
                new JWTClaimsSet.Builder()
                        .issuer(properties.teamId())
                        .issueTime(Date.from(now))
                        .expirationTime(Date.from(now.plus(CLIENT_SECRET_TTL)))
                        .audience(ISSUER)
                        .subject(clientId)
                        .build();
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(properties.keyId()).build(),
                        claims);
        try {
            jwt.sign(new ECDSASigner(privateKey()));
        } catch (JOSEException exception) {
            throw new CustomException(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED, exception);
        }
        return jwt.serialize();
    }

    private ECPrivateKey privateKey() {
        String pem =
                properties
                        .privateKey()
                        .replace("\\n", "\n")
                        .replace("-----BEGIN PRIVATE KEY-----", "")
                        .replace("-----END PRIVATE KEY-----", "")
                        .replaceAll("\\s", "");
        try {
            return (ECPrivateKey)
                    KeyFactory.getInstance("EC")
                            .generatePrivate(
                                    new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
        } catch (Exception exception) {
            log.error("Apple 개인키를 읽지 못했다: {}", exception.getClass().getSimpleName());
            throw new CustomException(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED, exception);
        }
    }

    private JwtDecoder decoder() {
        JwtDecoder current = idTokenDecoder;
        if (current != null) {
            return current;
        }
        JwtDecoder created = createDecoder(properties.clientId());
        idTokenDecoder = created;
        return created;
    }

    private JwtDecoder nativeDecoder() {
        JwtDecoder current = nativeIdTokenDecoder;
        if (current != null) {
            return current;
        }
        JwtDecoder created = createDecoder(properties.bundleId());
        nativeIdTokenDecoder = created;
        return created;
    }

    private static JwtDecoder createDecoder(String audience) {
        NimbusJwtDecoder created = NimbusJwtDecoder.withJwkSetUri(KEYS_URL).build();
        created.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        JwtValidators.createDefaultWithIssuer(ISSUER),
                        new JwtClaimValidator<List<String>>(
                                JwtClaimNames.AUD, aud -> aud != null && aud.contains(audience))));
        return created;
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new CustomException(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED);
        }
    }

    // Apple은 불린을 문자열("true")로 보내기도 한다.
    private static boolean isTrue(Object value) {
        return value instanceof Boolean bool
                ? bool
                : "true".equalsIgnoreCase(String.valueOf(value));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
