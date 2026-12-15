package com.ikae.snowthing.global.cache;

import java.time.Duration;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 레디스 캐시 저장소. 키는 {@code cache:} 접두사를 붙이고, 값은 JSON 문자열, 만료는 {@code SET PX}로 레디스가 잰다.
 *
 * <p>OffsetDateTime을 읽을 때 UTC로 바꾸지 않는다. 바꾸면 응답의 +09:00이 Z로 바뀌어 캐시에서 온 값과 원본 값의 모양이 달라진다. 모르는 필드는
 * 무시한다. 배포 중에 새 버전이 쓴 값을 옛 버전이 읽어도 깨지지 않게 하기 위해서다.
 *
 * <p>연결 실패, 시간 초과, 메모리 부족(noeviction)은 예외로 그대로 던진다. 서버 메모리로 넘어가는 것은 {@link TieredGlobalCache}가 한다.
 */
@Component
public class RedisCacheStore {

    static final String KEY_PREFIX = "cache:";

    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .disable(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .build();

    private final StringRedisTemplate redis;

    public RedisCacheStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    static String redisKey(String key) {
        return KEY_PREFIX + key;
    }

    <T> T get(String key, Class<T> type) {
        String json = redis.opsForValue().get(redisKey(key));
        if (json == null) {
            return null;
        }
        return JSON.readValue(json, type);
    }

    void put(String key, Object value, Duration ttl) {
        redis.opsForValue()
                .set(
                        redisKey(key),
                        JSON.writeValueAsString(value),
                        Duration.ofMillis(Math.max(1, ttl.toMillis())));
    }

    void evict(String key) {
        redis.delete(redisKey(key));
    }
}
