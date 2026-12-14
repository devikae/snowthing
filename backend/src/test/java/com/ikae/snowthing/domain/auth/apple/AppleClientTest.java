package com.ikae.snowthing.domain.auth.apple;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.ikae.snowthing.domain.auth.oauth2.OAuthUserProfile;
import com.ikae.snowthing.domain.member.entity.SocialProvider;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;

/**
 * Sign in with Apple 연동(IKA-150). Apple 서버는 MockRestServiceServer, id_token 서명 검증은 가짜 디코더로 대신한다.
 */
class AppleClientTest {

    private static final Instant NOW = Instant.parse("2026-12-12T00:00:00Z");
    private static final String RAW_NONCE = "raw-nonce-from-app";

    private KeyPair keyPair;
    private AppleProperties properties;
    private MockRestServiceServer server;
    private RestClient restClient;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        keyPair = generator.generateKeyPair();
        String pem =
                "-----BEGIN PRIVATE KEY-----\\n"
                        + Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded())
                        + "\\n-----END PRIVATE KEY-----";
        properties =
                new AppleProperties(
                        "org.snowthing.web",
                        "TEAM123456",
                        "KEY1234567",
                        pem,
                        "https://snowthing.org/api/v1/auth/oauth2/callback/apple",
                        "org.snowthing.app",
                        null);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
    }

    private AppleClient client(JwtDecoder web, JwtDecoder nativeDecoder) {
        return new AppleClient(
                properties, restClient, Clock.fixed(NOW, ZoneId.of("UTC")), web, nativeDecoder);
    }

    private static JwtDecoder decoderReturning(Map<String, Object> claims) {
        return token ->
                Jwt.withTokenValue(token)
                        .header("alg", "RS256")
                        .claims(map -> map.putAll(claims))
                        .build();
    }

    @Test
    @DisplayName(
            "client_secret은 .p8 키로 서명한 ES256 JWT이고 iss=팀 ID, sub=client_id, aud=Apple, kid=키 ID다")
    void clientSecret_IsSignedEs256Jwt() throws Exception {
        SignedJWT jwt = SignedJWT.parse(client(null, null).clientSecret("org.snowthing.web"));

        assertThat(jwt.verify(new ECDSAVerifier((ECPublicKey) keyPair.getPublic()))).isTrue();
        assertThat(jwt.getHeader().getKeyID()).isEqualTo("KEY1234567");
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("TEAM123456");
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("org.snowthing.web");
        assertThat(jwt.getJWTClaimsSet().getAudience())
                .containsExactly("https://appleid.apple.com");
        assertThat(jwt.getJWTClaimsSet().getExpirationTime().toInstant())
                .isEqualTo(NOW.plusSeconds(300));
    }

    @Test
    @DisplayName("인가는 form_post와 name email 범위로 연다")
    void authorizationUri_UsesFormPost() {
        String uri = client(null, null).authorizationUri("state-1").toString();

        assertThat(uri)
                .startsWith("https://appleid.apple.com/auth/authorize")
                .contains("response_mode=form_post", "scope=name%20email", "state=state-1");
    }

    @Test
    @DisplayName("웹 로그인: 코드를 바꾸고 id_token의 sub, 릴레이 이메일, 처음 온 이름, 철회용 토큰을 프로필에 담는다")
    void fetchProfile_RelayEmailAndFirstName() {
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("code=auth-code")))
                .andRespond(
                        withSuccess(
                                "{\"id_token\":\"id\",\"refresh_token\":\"apple-rt\"}",
                                MediaType.APPLICATION_JSON));
        AppleClient client =
                client(
                        decoderReturning(
                                Map.of(
                                        "sub", "001234.abcd",
                                        "email", "x7k2@privaterelay.appleid.com",
                                        "email_verified", "true",
                                        "is_private_email", "true")),
                        null);

        OAuthUserProfile profile = client.fetchProfile("auth-code", "홍길동");

        assertThat(profile.provider()).isEqualTo(SocialProvider.APPLE);
        assertThat(profile.providerUserId()).isEqualTo("001234.abcd");
        assertThat(profile.email()).isEqualTo("x7k2@privaterelay.appleid.com");
        assertThat(profile.emailAuthoritative()).isTrue();
        assertThat(profile.nickname()).isEqualTo("홍길동");
        assertThat(profile.providerRefreshToken()).isEqualTo("org.snowthing.web apple-rt");
        server.verify();
    }

    @Test
    @DisplayName("id_token 검증이 실패하면 로그인하지 않는다")
    void fetchProfile_InvalidIdToken_Rejected() {
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andRespond(withSuccess("{\"id_token\":\"bad\"}", MediaType.APPLICATION_JSON));
        AppleClient client =
                client(
                        token -> {
                            throw new JwtException("bad signature");
                        },
                        null);

        assertThatThrownBy(() -> client.fetchProfile("auth-code", null))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
    }

    @Test
    @DisplayName("네이티브: 토큰의 nonce가 SHA-256(원본 nonce) hex면 통과하고 인가 코드로 철회용 토큰을 받는다")
    void verifyNative_HashedNonce_Accepted() {
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andExpect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.containsString(
                                                "client_id=org.snowthing.app")))
                .andRespond(
                        withSuccess(
                                "{\"id_token\":\"same\",\"refresh_token\":\"native-rt\"}",
                                MediaType.APPLICATION_JSON));
        AppleClient client =
                client(
                        null,
                        decoderReturning(
                                Map.of(
                                        "sub",
                                        "001234.abcd",
                                        "email",
                                        "me@icloud.com",
                                        "email_verified",
                                        true,
                                        "nonce",
                                        AppleClient.sha256Hex(RAW_NONCE))));

        OAuthUserProfile profile = client.verifyNative("identity", RAW_NONCE, "code", " 홍길동 ");

        assertThat(profile.providerUserId()).isEqualTo("001234.abcd");
        assertThat(profile.nickname()).isEqualTo("홍길동");
        assertThat(profile.providerRefreshToken()).isEqualTo("org.snowthing.app native-rt");
    }

    @Test
    @DisplayName("네이티브: 토큰에 적힌 nonce를 그대로 보내면(재사용) 거부한다")
    void verifyNative_RawNonceEqualToClaim_Rejected() {
        AppleClient client =
                client(null, decoderReturning(Map.of("sub", "001234.abcd", "nonce", RAW_NONCE)));

        assertThatThrownBy(() -> client.verifyNative("identity", RAW_NONCE, null, null))
                .isInstanceOf(CustomException.class);
    }

    @Test
    @DisplayName("네이티브: nonce가 없으면 거부한다")
    void verifyNative_MissingNonce_Rejected() {
        AppleClient client = client(null, decoderReturning(Map.of("sub", "001234.abcd")));

        assertThatThrownBy(() -> client.verifyNative("identity", null, null, null))
                .isInstanceOf(CustomException.class);
    }

    @Test
    @DisplayName("네이티브: 인가 코드와 이름이 null이어도 로그인한다. 철회용 토큰은 없다")
    void verifyNative_NullCodeAndName() {
        AppleClient client =
                client(
                        null,
                        decoderReturning(
                                Map.of(
                                        "sub",
                                        "001234.abcd",
                                        "nonce",
                                        AppleClient.sha256Hex(RAW_NONCE))));

        OAuthUserProfile profile = client.verifyNative("identity", RAW_NONCE, null, null);

        assertThat(profile.providerRefreshToken()).isNull();
        assertThat(profile.nickname()).isNull();
        assertThat(profile.email()).isNull();
    }

    @Test
    @DisplayName("네이티브: 인가 코드 교환이 실패해도 로그인은 되고 철회용 토큰만 없다")
    void verifyNative_CodeExchangeFails_StillLogsIn() {
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andRespond(withServerError());
        AppleClient client =
                client(
                        null,
                        decoderReturning(
                                Map.of(
                                        "sub",
                                        "001234.abcd",
                                        "nonce",
                                        AppleClient.sha256Hex(RAW_NONCE))));

        assertThat(client.verifyNative("identity", RAW_NONCE, "code", null).providerRefreshToken())
                .isNull();
    }

    @Test
    @DisplayName("철회는 토큰을 받은 client_id로 보낸다")
    void revoke_UsesStoredClientId() {
        server.expect(requestTo("https://appleid.apple.com/auth/revoke"))
                .andExpect(
                        content()
                                .string(
                                        org.hamcrest.Matchers.allOf(
                                                org.hamcrest.Matchers.containsString(
                                                        "client_id=org.snowthing.app"),
                                                org.hamcrest.Matchers.containsString(
                                                        "token=native-rt"))))
                .andRespond(withSuccess());

        assertThat(client(null, null).revoke("org.snowthing.app native-rt")).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("키가 하나라도 없으면 Apple 로그인은 꺼져 있다")
    void notConfigured_WhenKeyMissing() {
        AppleProperties empty = new AppleProperties("a", "b", "c", "", "d", "", null);
        AppleClient client = new AppleClient(empty, restClient, Clock.systemUTC(), null, null);

        assertThat(client.isConfigured()).isFalse();
        assertThat(client.isNativeConfigured()).isFalse();
        assertThat(client.revoke("a token")).isFalse();
        assertThatThrownBy(() -> client.authorizationUri("s"))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED);
    }

    @Test
    @DisplayName("네이티브: 인가 코드의 사용자가 identity token과 다르면 철회용 토큰을 버리고 로그인은 한다")
    void verifyNative_CodeForAnotherUser_DropsToken() {
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andRespond(
                        withSuccess(
                                "{\"id_token\":\"other\",\"refresh_token\":\"other-rt\"}",
                                MediaType.APPLICATION_JSON));
        JwtDecoder decoder =
                token ->
                        Jwt.withTokenValue(token)
                                .header("alg", "RS256")
                                .claims(
                                        map -> {
                                            map.put(
                                                    "sub",
                                                    token.equals("other")
                                                            ? "999999.other"
                                                            : "001234.abcd");
                                            map.put("nonce", AppleClient.sha256Hex(RAW_NONCE));
                                        })
                                .build();

        OAuthUserProfile profile =
                client(null, decoder).verifyNative("identity", RAW_NONCE, "code", null);

        assertThat(profile.providerUserId()).isEqualTo("001234.abcd");
        assertThat(profile.providerRefreshToken()).isNull();
    }

    @Test
    @DisplayName("개인키가 깨져 있어도 철회는 예외 없이 false다")
    void revoke_BrokenKey_ReturnsFalse() {
        AppleProperties broken =
                new AppleProperties(
                        "org.snowthing.web",
                        "TEAM123456",
                        "KEY1234567",
                        "not-a-key",
                        "https://snowthing.org/cb",
                        "org.snowthing.app",
                        null);
        AppleClient client = new AppleClient(broken, restClient, Clock.systemUTC(), null, null);

        assertThat(client.revoke("org.snowthing.web rt")).isFalse();
    }
}
