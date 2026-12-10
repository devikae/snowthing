package com.ikae.snowthing.global.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.security.token.TokenAuthProperties;

import lombok.extern.slf4j.Slf4j;

/**
 * 기동 직후 Redis 연결을 미리 맺는다(IKA-136). Lettuce는 처음 쓸 때 연결하는데, 차가운 JVM의 첫 연결과 인증이 시간 제한(운영 200ms)을 넘어 첫
 * 요청이 실패한 적이 있다(06_rollout_record.md 8장). 속도 제한은 MySQL로 넘어가 티가 안 났지만 토큰 재발급은 503으로 보인다.
 *
 * <p>Redis를 쓰는 기능(토큰 또는 Redis 속도 제한)이 켜져 있을 때만 부른다. 실패해도 기동은 막지 않고 WARN만 남긴다. 다음 요청이 다시 연결한다.
 */
@Slf4j
@Component
public class RedisConnectionWarmup {

    private final StringRedisTemplate redis;
    private final boolean needed;

    public RedisConnectionWarmup(
            StringRedisTemplate redis,
            TokenAuthProperties tokenAuthProperties,
            @Value("${snowthing.rate-limit.store:mysql}") String rateLimitStore) {
        this.redis = redis;
        this.needed = tokenAuthProperties.enabled() || "redis".equalsIgnoreCase(rateLimitStore);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        if (!needed) {
            return;
        }
        try {
            redis.execute((RedisCallback<String>) connection -> connection.ping());
            log.info("Redis 연결 준비 완료");
        } catch (RuntimeException exception) {
            log.warn("기동 시 Redis 연결 실패: {}", exception.getClass().getSimpleName());
        }
    }
}
