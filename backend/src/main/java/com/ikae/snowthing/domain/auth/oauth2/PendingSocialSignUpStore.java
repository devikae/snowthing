package com.ikae.snowthing.domain.auth.oauth2;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.auth.apple.ProviderTokenCipher;
import com.ikae.snowthing.domain.member.entity.SocialProvider;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

/**
 * 처음 온 소셜 사용자의 가입 대기 프로필을 HTTP 세션 대신 Redis에 10분 둔다(IKA-138, 설계 02_token.md 10장).
 *
 * <ul>
 *   <li>키 {@code auth:oauth-pending:{무작위 id}}, 문자열, TTL 10분. 브라우저 쿠키 {@code
 *       SNOWTHING_OAUTH_PENDING}에는 id만 둔다. 이메일 같은 프로필은 브라우저로 나가지 않는다.
 *   <li>가입 완료는 {@code GETDEL}로 한 번만 꺼낸다. 같은 id로 동시에 두 번 가입하면 하나만 프로필을 받는다. 가입이 검증(닉네임 중복 등)에서 실패하면
 *       남은 시간만큼 되돌려 놓아 처음부터 다시 하지 않게 한다.
 *   <li>Redis에 닿지 못하면 503({@code AUTH_023}). 신규 소셜 가입만 잠시 막히고 기존 회원의 소셜 로그인은 Redis 없이 된다.
 * </ul>
 */
@Component
public class PendingSocialSignUpStore {

    public static final String COOKIE_NAME = "SNOWTHING_OAUTH_PENDING";
    static final String KEY_PREFIX = "auth:oauth-pending:";
    static final Duration TTL = Duration.ofMinutes(10);
    private static final int ID_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final StringRedisTemplate redis;
    // IKA-150 가입 대기 중에도 Apple 리프레시 토큰을 Redis에 평문으로 두지 않는다.
    private final ProviderTokenCipher tokenCipher;
    private final boolean secureCookies;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public PendingSocialSignUpStore(
            StringRedisTemplate redis,
            ProviderTokenCipher tokenCipher,
            @Value("${snowthing.web.secure-cookies:false}") boolean secureCookies,
            Clock clock) {
        this.redis = redis;
        this.tokenCipher = tokenCipher;
        this.secureCookies = secureCookies;
        this.clock = clock;
    }

    /** 프로필을 저장하고 id 쿠키를 내린다. 만료 시각은 지금부터 10분이다. */
    public void save(HttpServletResponse response, OAuthUserProfile profile, String returnUrl) {
        save(response, profile, returnUrl, null, null);
    }

    /** 앱 로그인에서 시작한 가입이면 앱 주소를 함께 둔다(IKA-148). */
    public void save(
            HttpServletResponse response,
            OAuthUserProfile profile,
            String returnUrl,
            String appRedirectUri,
            String codeChallenge) {
        byte[] bytes = new byte[ID_BYTES];
        secureRandom.nextBytes(bytes);
        String id = ENCODER.encodeToString(bytes);
        PendingSocialSignUp pending =
                PendingSocialSignUp.of(
                        profile,
                        returnUrl,
                        Instant.now(clock).plus(TTL),
                        appRedirectUri,
                        codeChallenge);
        store(id, pending, TTL);
        response.addCookie(cookie(id, TTL));
    }

    /**
     * 쿠키 없이 저장하고 id를 돌려준다. Apple 네이티브 로그인(IKA-150)은 앱 API로 오므로 브라우저 쿠키를 바로 줄 수 없다. 앱이 시스템 브라우저로
     * {@link #attach}하는 주소를 열어 쿠키를 받는다.
     */
    public String saveDetached(
            OAuthUserProfile profile,
            String returnUrl,
            String appRedirectUri,
            String codeChallenge) {
        byte[] bytes = new byte[ID_BYTES];
        secureRandom.nextBytes(bytes);
        String id = ENCODER.encodeToString(bytes);
        store(
                id,
                PendingSocialSignUp.of(
                        profile,
                        returnUrl,
                        Instant.now(clock).plus(TTL),
                        appRedirectUri,
                        codeChallenge),
                TTL);
        return id;
    }

    /** {@link #saveDetached}로 둔 대기 정보가 있으면 그 id 쿠키를 내린다. 없거나 만료됐으면 false다. */
    public boolean attach(HttpServletResponse response, String id) {
        if (id == null || id.isBlank() || id.length() > 64) {
            return false;
        }
        Long ttlSeconds;
        try {
            ttlSeconds = redis.getExpire(KEY_PREFIX + id);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
        if (ttlSeconds == null || ttlSeconds <= 0) {
            return false;
        }
        response.addCookie(cookie(id, Duration.ofSeconds(ttlSeconds)));
        return true;
    }

    /** 지우지 않고 읽는다. 동의 화면이 제공자 이름을 보여줄 때 쓴다. */
    public Optional<PendingSocialSignUp> peek(HttpServletRequest request) {
        String id = cookieValue(request);
        if (id == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(redis.opsForValue().get(KEY_PREFIX + id))
                    .flatMap(this::decode);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    /** 한 번만 꺼낸다(GETDEL). */
    public Optional<Consumed> consume(HttpServletRequest request) {
        String id = cookieValue(request);
        if (id == null) {
            return Optional.empty();
        }
        String value;
        try {
            value = redis.opsForValue().getAndDelete(KEY_PREFIX + id);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
        return Optional.ofNullable(value)
                .flatMap(this::decode)
                .map(pending -> new Consumed(id, pending));
    }

    /** 꺼낸 뒤 가입이 실패하면 남은 시간만큼 되돌려 놓는다. 시간이 지났으면 버린다. 되돌리기 실패는 다시 시작하면 되므로 삼킨다. */
    public void restore(Consumed consumed) {
        Duration remaining = Duration.between(Instant.now(clock), consumed.pending().expiresAt());
        if (remaining.isNegative() || remaining.isZero()) {
            return;
        }
        try {
            store(consumed.id(), consumed.pending(), remaining);
        } catch (RuntimeException ignored) {
            // 사용자는 소셜 로그인을 다시 시작하면 된다.
        }
    }

    public void clearCookie(HttpServletResponse response) {
        response.addCookie(cookie("", Duration.ZERO));
    }

    private void store(String id, PendingSocialSignUp pending, Duration ttl) {
        try {
            redis.opsForValue().set(KEY_PREFIX + id, encode(pending), ttl);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    private static CustomException unavailable(RuntimeException cause) {
        if (cause instanceof CustomException custom) {
            return custom;
        }
        return new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
    }

    private String encode(PendingSocialSignUp pending) {
        return String.join(
                ".",
                field(pending.provider().name()),
                field(pending.providerUserId()),
                field(pending.email()),
                field(Boolean.toString(pending.emailAuthoritative())),
                field(pending.nickname()),
                field(pending.returnUrl()),
                field(Long.toString(pending.expiresAt().getEpochSecond())),
                field(pending.appRedirectUri()),
                field(pending.codeChallenge()),
                field(tokenCipher.encrypt(pending.providerRefreshToken())));
    }

    private Optional<PendingSocialSignUp> decode(String value) {
        String[] parts = value.split("\\.", -1);
        // 8, 9번째 칸(앱 주소, PKCE challenge, IKA-148)은 나중에 붙었다. 배포 직전에 저장한 7칸 값도 읽는다.
        // 10번째 칸(제공자 리프레시 토큰, IKA-150)도 나중에 붙었다.
        if (parts.length != 7 && parts.length != 9 && parts.length != 10) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                    new PendingSocialSignUp(
                            SocialProvider.valueOf(text(parts[0])),
                            text(parts[1]),
                            text(parts[2]),
                            Boolean.parseBoolean(text(parts[3])),
                            text(parts[4]),
                            text(parts[5]),
                            Instant.ofEpochSecond(Long.parseLong(text(parts[6]))),
                            parts.length >= 9 ? text(parts[7]) : null,
                            parts.length >= 9 ? text(parts[8]) : null,
                            parts.length == 10 ? tokenCipher.decrypt(text(parts[9])) : null));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

    // null은 "~"로 둔다. base64url에 없는 글자라 빈 문자열과 구분된다.
    private static String field(String value) {
        return value == null ? "~" : ENCODER.encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String text(String field) {
        return "~".equals(field) ? null : new String(DECODER.decode(field), StandardCharsets.UTF_8);
    }

    private static String cookieValue(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private Cookie cookie(String value, Duration maxAge) {
        Cookie cookie = new Cookie(COOKIE_NAME, value);
        cookie.setHttpOnly(true);
        cookie.setSecure(secureCookies);
        cookie.setPath(OAuthStateCookie.COOKIE_PATH);
        cookie.setMaxAge((int) maxAge.toSeconds());
        cookie.setAttribute("SameSite", "Lax");
        return cookie;
    }

    /** GETDEL로 꺼낸 대기 프로필과 그 id. 가입이 실패하면 {@link #restore}에 넘긴다. */
    public record Consumed(String id, PendingSocialSignUp pending) {}
}
