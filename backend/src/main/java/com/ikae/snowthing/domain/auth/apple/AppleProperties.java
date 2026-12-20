package com.ikae.snowthing.domain.auth.apple;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Sign in with Apple 설정(IKA-150). 키는 환경변수로만 넣는다. 하나라도 비면 Apple 로그인은 꺼진 채로 백엔드가 뜬다.
 *
 * @param clientId Services ID(웹 로그인용, 예: org.snowthing.web)
 * @param teamId Apple Developer 팀 ID
 * @param keyId Sign in with Apple 키 ID
 * @param privateKey 키 파일(.p8) 내용. PEM 그대로 또는 BEGIN, END 줄을 뺀 base64
 * @param redirectUri Apple에 등록한 반환 주소({@code .../api/v1/auth/oauth2/callback/apple})
 * @param bundleId iOS 앱 번들 ID. 네이티브 로그인(expo-apple-authentication) identity token의 aud다. 비면 네이티브
 *     로그인만 꺼진다
 * @param tokenEncryptionKey 저장하는 Apple 리프레시 토큰을 암호화하는 키. 비면 이메일 인증 비밀값에서 용도를 붙여 파생한다
 */
@ConfigurationProperties(prefix = "snowthing.oauth2.apple")
public record AppleProperties(
        String clientId,
        String teamId,
        String keyId,
        String privateKey,
        String redirectUri,
        String bundleId,
        String tokenEncryptionKey) {

    public boolean isConfigured() {
        return present(clientId)
                && present(teamId)
                && present(keyId)
                && present(privateKey)
                && present(redirectUri);
    }

    /** 네이티브 로그인은 웹용 Services ID, 반환 주소 없이 번들 ID와 키만 있으면 된다. */
    public boolean isNativeConfigured() {
        return present(bundleId) && present(teamId) && present(keyId) && present(privateKey);
    }

    /** 키가 하나라도 들어 있는지. 아무것도 없으면 일부러 끈 것으로 본다. */
    public boolean anyKeyPresent() {
        return present(clientId)
                || present(teamId)
                || present(keyId)
                || present(privateKey)
                || present(bundleId);
    }

    /** 웹 로그인(Services ID)을 켜는 데 빠진 환경변수 이름. */
    public List<String> missingWebEnv() {
        List<String> missing = new ArrayList<>();
        addIfBlank(missing, clientId, "SNOWTHING_APPLE_CLIENT_ID");
        addIfBlank(missing, teamId, "SNOWTHING_APPLE_TEAM_ID");
        addIfBlank(missing, keyId, "SNOWTHING_APPLE_KEY_ID");
        addIfBlank(missing, privateKey, "SNOWTHING_APPLE_PRIVATE_KEY");
        addIfBlank(missing, redirectUri, "SNOWTHING_APPLE_REDIRECT_URI");
        return missing;
    }

    /** iOS 네이티브 로그인을 켜는 데 빠진 환경변수 이름. */
    public List<String> missingNativeEnv() {
        List<String> missing = new ArrayList<>();
        addIfBlank(missing, bundleId, "SNOWTHING_APPLE_BUNDLE_ID");
        addIfBlank(missing, teamId, "SNOWTHING_APPLE_TEAM_ID");
        addIfBlank(missing, keyId, "SNOWTHING_APPLE_KEY_ID");
        addIfBlank(missing, privateKey, "SNOWTHING_APPLE_PRIVATE_KEY");
        return missing;
    }

    private static void addIfBlank(List<String> missing, String value, String envName) {
        if (!present(value)) {
            missing.add(envName);
        }
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
