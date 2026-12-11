package com.ikae.snowthing.domain.auth.app;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

/**
 * 앱 로그인용 1회용 코드를 Redis에 둔다(IKA-148).
 *
 * <ul>
 *   <li>키 {@code auth:app-code:{코드}}, 값 {@code 회원 공개 ID:auth_time(초)}, TTL은 {@code
 *       snowthing.auth.app.code-ttl}(기본 60초).
 *   <li>코드는 32바이트 무작위 값이라 추측할 수 없다. 꺼낼 때 {@code GETDEL}로 지워 두 번 쓸 수 없다. 동시에 두 번 와도 하나만 값을 받는다.
 *   <li>Redis에 닿지 못하면 503({@code AUTH_023}). 앱 로그인만 잠시 막히고 웹 로그인은 그대로 된다.
 * </ul>
 */
@Component
public class AppLoginCodeStore {

    static final String KEY_PREFIX = "auth:app-code:";
    private static final int CODE_BYTES = 32;

    private final StringRedisTemplate redis;
    private final AppAuthProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public AppLoginCodeStore(StringRedisTemplate redis, AppAuthProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public String issue(String publicId, Instant authTime) {
        byte[] bytes = new byte[CODE_BYTES];
        secureRandom.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try {
            redis.opsForValue()
                    .set(
                            key(code),
                            publicId + ":" + authTime.getEpochSecond(),
                            properties.codeTtl());
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        return code;
    }

    /** 한 번만 꺼낸다. 없거나 만료됐거나 이미 썼으면 빈 값이다. */
    public Optional<Entry> consume(String code) {
        if (code == null || code.isBlank() || code.length() > 128) {
            return Optional.empty();
        }
        String value;
        try {
            value = redis.opsForValue().getAndDelete(key(code));
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        if (value == null) {
            return Optional.empty();
        }
        int colon = value.lastIndexOf(':');
        if (colon <= 0) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                    new Entry(
                            value.substring(0, colon),
                            Instant.ofEpochSecond(Long.parseLong(value.substring(colon + 1)))));
        } catch (NumberFormatException exception) {
            return Optional.empty();
        }
    }

    private static String key(String code) {
        return KEY_PREFIX + code;
    }

    /**
     * @param authTime 처음 로그인한 시각. 토큰의 auth_time으로 이어진다
     */
    public record Entry(String publicId, Instant authTime) {}
}
