package com.ikae.snowthing.domain.auth.apple;

import java.time.Duration;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * Apple이 처음 로그인할 때만 폼으로 보내는 이름을 콜백 GET까지 잠시 둔다(IKA-150).
 *
 * <p>Apple은 이름, 이메일을 요청하면 콜백을 다른 사이트 POST(form_post)로 보낸다. SameSite=Lax인 state 쿠키가 실리지 않아 POST는 같은
 * 주소의 GET으로 넘기기만 하고, 이름은 state를 키로 Redis에 10분 둔다. 이름은 닉네임 후보일 뿐이라 Redis가 실패하면 버린다.
 */
@Slf4j
@Component
public class AppleNameStash {

    static final String KEY_PREFIX = "auth:apple-name:";
    private static final Duration TTL = Duration.ofMinutes(10);
    private static final int MAX_STATE_LENGTH = 128;

    private final StringRedisTemplate redis;

    public AppleNameStash(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void put(String state, String name) {
        if (!usableState(state) || name == null || name.isBlank()) {
            return;
        }
        try {
            redis.opsForValue().set(KEY_PREFIX + state, name, TTL);
        } catch (RuntimeException exception) {
            log.warn("Apple 이름 임시 저장 실패: {}", exception.getClass().getSimpleName());
        }
    }

    public Optional<String> take(String state) {
        if (!usableState(state)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(redis.opsForValue().getAndDelete(KEY_PREFIX + state));
        } catch (RuntimeException exception) {
            log.warn("Apple 이름 읽기 실패: {}", exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static boolean usableState(String state) {
        return state != null && !state.isBlank() && state.length() <= MAX_STATE_LENGTH;
    }
}
