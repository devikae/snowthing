package com.ikae.snowthing.domain.auth.app;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * 앱 로그인 PKCE(RFC 7636, S256만). 앱은 로그인마다 code_verifier를 만들어 두고 challenge만 시작할 때 보낸다. 1회용 코드가 딥링크에서
 * 다른 앱에 가로채여도 verifier가 없으면 토큰으로 바꿀 수 없다.
 */
public final class Pkce {

    public static final String METHOD_S256 = "S256";
    // SHA-256 32바이트의 base64url(패딩 없음)은 43자다.
    private static final Pattern CHALLENGE = Pattern.compile("^[A-Za-z0-9_-]{43}$");
    private static final Pattern VERIFIER = Pattern.compile("^[A-Za-z0-9._~-]{43,128}$");

    private Pkce() {}

    public static boolean isValidChallenge(String challenge) {
        return challenge != null && CHALLENGE.matcher(challenge).matches();
    }

    /** verifier 형식이 맞고 S256(verifier)가 challenge와 같은지. 비교는 상수 시간이다. */
    public static boolean matches(String verifier, String challenge) {
        if (verifier == null || challenge == null || !VERIFIER.matcher(verifier).matches()) {
            return false;
        }
        return MessageDigest.isEqual(
                s256(verifier).getBytes(StandardCharsets.US_ASCII),
                challenge.getBytes(StandardCharsets.US_ASCII));
    }

    public static String s256(String verifier) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
