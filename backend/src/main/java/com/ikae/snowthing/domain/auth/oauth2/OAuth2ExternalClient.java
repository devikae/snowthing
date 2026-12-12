package com.ikae.snowthing.domain.auth.oauth2;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.ikae.snowthing.domain.auth.apple.AppleClient;
import com.ikae.snowthing.domain.auth.apple.AppleNameStash;
import com.ikae.snowthing.domain.member.entity.SocialProvider;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import tools.jackson.databind.JsonNode;

@Component
public class OAuth2ExternalClient {

    private static final String GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String GOOGLE_USER_INFO_URL =
            "https://openidconnect.googleapis.com/v1/userinfo";
    private static final String GOOGLE_SCOPE = "openid email profile";

    private static final String NAVER_AUTH_URL = "https://nid.naver.com/oauth2.0/authorize";
    private static final String NAVER_TOKEN_URL = "https://nid.naver.com/oauth2.0/token";
    private static final String NAVER_USER_INFO_URL = "https://openapi.naver.com/v1/nid/me";

    private static final String KAKAO_AUTH_URL = "https://kauth.kakao.com/oauth/authorize";
    private static final String KAKAO_TOKEN_URL = "https://kauth.kakao.com/oauth/token";
    private static final String KAKAO_USER_INFO_URL = "https://kapi.kakao.com/v2/user/me";

    private final OAuth2Properties properties;
    private final RestClient restClient;
    private final AppleClient appleClient;
    private final AppleNameStash appleNameStash;

    @Autowired
    public OAuth2ExternalClient(
            OAuth2Properties properties, AppleClient appleClient, AppleNameStash appleNameStash) {
        this(properties, createRestClient(properties), appleClient, appleNameStash);
    }

    OAuth2ExternalClient(OAuth2Properties properties, RestClient restClient) {
        this(properties, restClient, null, null);
    }

    OAuth2ExternalClient(
            OAuth2Properties properties,
            RestClient restClient,
            AppleClient appleClient,
            AppleNameStash appleNameStash) {
        this.properties = properties;
        this.restClient = restClient;
        this.appleClient = appleClient;
        this.appleNameStash = appleNameStash;
    }

    /** 설정이 끝나 로그인 버튼을 보여 줄 수 있는 제공자인지. */
    public boolean isConfigured(SocialProvider provider) {
        if (provider == SocialProvider.APPLE) {
            return appleClient != null && appleClient.isConfigured();
        }
        return properties.isConfigured(provider);
    }

    public URI buildAuthorizationUri(SocialProvider provider, String state) {
        if (provider == SocialProvider.APPLE) {
            return requireApple().authorizationUri(state);
        }
        OAuth2Properties.Provider config = requireConfigured(provider);
        return switch (provider) {
            case GOOGLE ->
                    UriComponentsBuilder.fromUriString(GOOGLE_AUTH_URL)
                            .queryParam("response_type", "code")
                            .queryParam("client_id", config.clientId())
                            .queryParam("redirect_uri", config.redirectUri())
                            .queryParam("scope", GOOGLE_SCOPE)
                            .queryParam("state", state)
                            .encode()
                            .build()
                            .toUri();
            case NAVER, KAKAO ->
                    UriComponentsBuilder.fromUriString(
                                    provider == SocialProvider.NAVER
                                            ? NAVER_AUTH_URL
                                            : KAKAO_AUTH_URL)
                            .queryParam("response_type", "code")
                            .queryParam("client_id", config.clientId())
                            .queryParam("redirect_uri", config.redirectUri())
                            .queryParam("state", state)
                            .encode()
                            .build()
                            .toUri();
            case APPLE -> throw new IllegalStateException("Apple은 위에서 처리한다");
        };
    }

    public OAuthUserProfile fetchUserProfile(SocialProvider provider, String code, String state) {
        if (code == null || code.isBlank()) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        if (provider == SocialProvider.APPLE) {
            // 처음 로그인 때만 폼으로 온 이름을 콜백 POST가 state로 맡겨 두었다(IKA-150).
            String name = appleNameStash == null ? null : appleNameStash.take(state).orElse(null);
            return requireApple().fetchProfile(code, name);
        }
        OAuth2Properties.Provider config = requireConfigured(provider);
        String accessToken = requestAccessToken(provider, config, code, state);
        return requestUserProfile(provider, accessToken);
    }

    private String requestAccessToken(
            SocialProvider provider, OAuth2Properties.Provider config, String code, String state) {
        MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
        formData.add("grant_type", "authorization_code");
        formData.add("client_id", config.clientId());
        formData.add("redirect_uri", config.redirectUri());
        formData.add("code", code);
        if (config.hasClientSecret()) {
            formData.add("client_secret", config.clientSecret());
        }
        if (provider == SocialProvider.NAVER && state != null && !state.isBlank()) {
            formData.add("state", state);
        }

        String tokenUrl =
                switch (provider) {
                    case GOOGLE -> GOOGLE_TOKEN_URL;
                    case NAVER -> NAVER_TOKEN_URL;
                    case KAKAO -> KAKAO_TOKEN_URL;
                    case APPLE -> throw new IllegalStateException("Apple은 AppleClient가 처리한다");
                };

        try {
            JsonNode response =
                    restClient
                            .post()
                            .uri(tokenUrl)
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .body(formData)
                            .retrieve()
                            .body(JsonNode.class);
            if (response == null) {
                throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
            }
            String accessToken = response.path("access_token").asText("");
            if (accessToken.isBlank()) {
                throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
            }
            return accessToken;
        } catch (CustomException exception) {
            throw exception;
        } catch (RestClientException | IllegalStateException exception) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED, exception);
        }
    }

    private OAuthUserProfile requestUserProfile(SocialProvider provider, String accessToken) {
        String userInfoUrl =
                switch (provider) {
                    case GOOGLE -> GOOGLE_USER_INFO_URL;
                    case NAVER -> NAVER_USER_INFO_URL;
                    case KAKAO -> KAKAO_USER_INFO_URL;
                    case APPLE -> throw new IllegalStateException("Apple은 AppleClient가 처리한다");
                };
        try {
            JsonNode response =
                    restClient
                            .get()
                            .uri(userInfoUrl)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                            .retrieve()
                            .body(JsonNode.class);
            if (response == null) {
                throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
            }
            return switch (provider) {
                case GOOGLE -> parseGoogleProfile(response);
                case NAVER -> parseNaverProfile(response);
                case KAKAO -> parseKakaoProfile(response);
                case APPLE -> throw new IllegalStateException("Apple은 AppleClient가 처리한다");
            };
        } catch (CustomException exception) {
            throw exception;
        } catch (RestClientException | IllegalStateException exception) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED, exception);
        }
    }

    private OAuthUserProfile parseGoogleProfile(JsonNode root) {
        String sub = root.path("sub").asText("").trim();
        if (sub.isBlank()) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        String email = nullIfBlank(root.path("email").asText(null));
        boolean emailAuthoritative =
                root.path("email_verified").asBoolean(false)
                        && isGoogleAuthoritativeEmail(email, root.path("hd").asText(null));
        String name = nullIfBlank(root.path("name").asText(null));
        return new OAuthUserProfile(SocialProvider.GOOGLE, sub, email, emailAuthoritative, name);
    }

    private OAuthUserProfile parseNaverProfile(JsonNode root) {
        String resultCode = root.path("resultcode").asText("");
        JsonNode response = root.path("response");
        String id = response.path("id").asText("").trim();
        if (!"00".equals(resultCode) || id.isBlank()) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        String email = nullIfBlank(response.path("email").asText(null));
        String nickname =
                nullIfBlank(response.path("nickname").asText(response.path("name").asText(null)));
        return new OAuthUserProfile(SocialProvider.NAVER, id, email, false, nickname);
    }

    /**
     * 카카오는 이메일 동의를 받았고 카카오가 인증한 유효한 이메일일 때만 이메일을 쓴다. 그 밖에는 이메일 없음으로 보고 가입을 막는다. 네이버와 같이 이메일을 회원
     * 이메일의 근거로 쓰지 않는다(emailAuthoritative=false).
     */
    private OAuthUserProfile parseKakaoProfile(JsonNode root) {
        String id = root.path("id").asText("").trim();
        if (id.isBlank() || "0".equals(id)) {
            throw new CustomException(ErrorCode.OAUTH_AUTHENTICATION_FAILED);
        }
        JsonNode account = root.path("kakao_account");
        boolean usableEmail =
                account.path("is_email_valid").asBoolean(false)
                        && account.path("is_email_verified").asBoolean(false);
        String email = usableEmail ? nullIfBlank(account.path("email").asText(null)) : null;
        String nickname =
                nullIfBlank(
                        account.path("profile")
                                .path("nickname")
                                .asText(root.path("properties").path("nickname").asText(null)));
        return new OAuthUserProfile(SocialProvider.KAKAO, id, email, false, nickname);
    }

    private AppleClient requireApple() {
        if (appleClient == null || !appleClient.isConfigured()) {
            throw new CustomException(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED);
        }
        return appleClient;
    }

    private OAuth2Properties.Provider requireConfigured(SocialProvider provider) {
        if (!properties.isConfigured(provider)) {
            throw new CustomException(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED);
        }
        return properties.providerConfig(provider);
    }

    private static String nullIfBlank(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static boolean isGoogleAuthoritativeEmail(String email, String hostedDomain) {
        if (email == null) {
            return false;
        }
        String normalizedEmail = email.toLowerCase(Locale.ROOT);
        return normalizedEmail.endsWith("@gmail.com") || nullIfBlank(hostedDomain) != null;
    }

    private static RestClient createRestClient(OAuth2Properties properties) {
        HttpClient httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(
                                Duration.ofMillis(properties.effectiveConnectTimeoutMillis()))
                        .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(properties.effectiveReadTimeoutMillis()));
        return RestClient.builder().requestFactory(requestFactory).build();
    }
}
