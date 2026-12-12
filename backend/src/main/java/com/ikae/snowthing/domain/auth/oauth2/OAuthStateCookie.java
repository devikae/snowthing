package com.ikae.snowthing.domain.auth.oauth2;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.member.entity.SocialProvider;

/**
 * 소셜 인가 state 목록을 HTTP 세션 대신 서명한 단기 쿠키에 둔다(IKA-138, 설계 02_token.md 10장).
 *
 * <ul>
 *   <li>쿠키 {@code SNOWTHING_OAUTH_STATE}: HttpOnly, SameSite=Lax, Path={@code /api/v1/auth/oauth2},
 *       10분. Secure는 {@code snowthing.web.secure-cookies}를 따른다.
 *   <li>값은 {@code 내용.서명}. 서명은 HMAC-SHA256이라 클라이언트가 returnUrl이나 연결할 회원 id를 바꿔치기할 수 없다. 내용은 암호화하지
 *       않는다(state, 이동할 경로, 회원 내부 id뿐이고 HttpOnly다).
 *   <li>서버가 기억하지 않으므로 콜백이 쓴 state를 뺀 새 쿠키를 내려 재사용을 막는다. 쓰기 전 쿠키를 다시 보내는 재생은 막지 못하지만, 그때도 제공자의 인가
 *       코드가 한 번만 쓰여 로그인으로 이어지지 않는다.
 *   <li>키는 {@code snowthing.auth.oauth-state.key}. 비어 있으면 운영에 이미 있는 이메일 인증 비밀값에서 용도를 붙여 파생한다(새 환경
 *       변수 없이 동작).
 * </ul>
 */
@Component
public class OAuthStateCookie {

    public static final String COOKIE_NAME = "SNOWTHING_OAUTH_STATE";
    public static final String COOKIE_PATH = "/api/v1/auth/oauth2";
    static final Duration MAX_AGE = Duration.ofMinutes(10);
    private static final String KEY_PURPOSE = "snowthing-oauth-state-v1";
    private static final String ENTRY_SEPARATOR = "~";
    private static final String FIELD_SEPARATOR = ":";
    private static final String NO_MEMBER = "-";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] key;
    private final boolean secureCookies;
    private final Clock clock;

    public OAuthStateCookie(
            @Value("${snowthing.auth.oauth-state.key:}") String key,
            @Value("${snowthing.email.verification.secret}") String fallbackSecret,
            @Value("${snowthing.web.secure-cookies:false}") boolean secureCookies,
            Clock clock) {
        this.key =
                key != null && !key.isBlank()
                        ? key.getBytes(StandardCharsets.UTF_8)
                        : hmac(
                                fallbackSecret.getBytes(StandardCharsets.UTF_8),
                                KEY_PURPOSE.getBytes(StandardCharsets.UTF_8));
        this.secureCookies = secureCookies;
        this.clock = clock;
    }

    /** 서명이 맞고 만료되지 않은 state만 돌려준다. 쿠키가 없거나 서명이 틀리면 빈 목록이다. */
    public List<OAuthAuthorizationState> read(HttpServletRequest request) {
        String value = cookieValue(request);
        if (value == null) {
            return List.of();
        }
        int dot = value.lastIndexOf('.');
        if (dot <= 0) {
            return List.of();
        }
        String payload = value.substring(0, dot);
        byte[] signature;
        try {
            signature = DECODER.decode(value.substring(dot + 1));
        } catch (IllegalArgumentException exception) {
            return List.of();
        }
        if (!MessageDigest.isEqual(sign(payload), signature)) {
            return List.of();
        }
        try {
            return decode(payload);
        } catch (RuntimeException exception) {
            return List.of();
        }
    }

    /** 목록을 쿠키로 내린다. 비었으면 쿠키를 지운다. */
    public void write(HttpServletResponse response, List<OAuthAuthorizationState> states) {
        if (states.isEmpty()) {
            response.addCookie(cookie("", Duration.ZERO));
            return;
        }
        String payload = encode(states);
        String value = payload + "." + ENCODER.encodeToString(sign(payload));
        response.addCookie(cookie(value, MAX_AGE));
    }

    private List<OAuthAuthorizationState> decode(String payload) {
        Instant now = Instant.now(clock);
        List<OAuthAuthorizationState> states = new ArrayList<>();
        for (String entry : payload.split(ENTRY_SEPARATOR)) {
            String[] fields = entry.split(FIELD_SEPARATOR, -1);
            // 6, 7번째 칸(앱 주소, PKCE challenge)은 앱 로그인(IKA-148)에만 있다.
            if (fields.length != 5 && fields.length != 7) {
                return List.of();
            }
            OAuthAuthorizationState state =
                    new OAuthAuthorizationState(
                            SocialProvider.valueOf(fields[0]),
                            fields[1],
                            new String(DECODER.decode(fields[2]), StandardCharsets.UTF_8),
                            Instant.ofEpochSecond(Long.parseLong(fields[3])),
                            NO_MEMBER.equals(fields[4]) ? null : Long.valueOf(fields[4]),
                            fields.length == 7
                                    ? new String(DECODER.decode(fields[5]), StandardCharsets.UTF_8)
                                    : null,
                            fields.length == 7 ? fields[6] : null);
            if (now.isBefore(state.expiresAt())) {
                states.add(state);
            }
        }
        return states;
    }

    private static String encode(List<OAuthAuthorizationState> states) {
        List<String> entries = new ArrayList<>();
        for (OAuthAuthorizationState state : states) {
            String entry =
                    String.join(
                            FIELD_SEPARATOR,
                            state.provider().name(),
                            state.state(),
                            ENCODER.encodeToString(
                                    state.returnUrl().getBytes(StandardCharsets.UTF_8)),
                            Long.toString(state.expiresAt().getEpochSecond()),
                            state.linkMemberId() == null
                                    ? NO_MEMBER
                                    : state.linkMemberId().toString());
            // 앱 로그인(IKA-148)일 때만 앱 주소와 PKCE challenge(base64url이라 구분자가 없다)를 붙인다. 웹 로그인 쿠키는 이전 형식
            // 그대로라 되돌려 배포해도 읽힌다.
            if (state.appRedirectUri() != null) {
                entry +=
                        FIELD_SEPARATOR
                                + ENCODER.encodeToString(
                                        state.appRedirectUri().getBytes(StandardCharsets.UTF_8))
                                + FIELD_SEPARATOR
                                + state.codeChallenge();
            }
            entries.add(entry);
        }
        return String.join(ENTRY_SEPARATOR, entries);
    }

    private byte[] sign(String payload) {
        return hmac(key, payload.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String cookieValue(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private Cookie cookie(String value, Duration maxAge) {
        Cookie cookie = new Cookie(COOKIE_NAME, value);
        cookie.setHttpOnly(true);
        cookie.setSecure(secureCookies);
        cookie.setPath(COOKIE_PATH);
        cookie.setMaxAge((int) maxAge.toSeconds());
        cookie.setAttribute("SameSite", "Lax");
        return cookie;
    }
}
