package com.ikae.snowthing.global.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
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
 * <p>메인 스레드에서 동기로 돈다. 그래서 Redis가 죽어 있으면 기동 완료(readiness)가 최대 약 5초 늦어진다. 지금 헬스 체크는 /actuator/health라
 * 영향이 없다. readiness 프로브를 쓰게 되면 별도 스레드로 옮긴다.
 *
 * <p>Redis를 쓰는 기능(토큰, Redis 속도 제한, Redis 글로벌 캐시, 선착순)이 켜져 있을 때만 부른다. 실패해도 기동은 막지 않고 WARN만 남긴다. 다음
 * 요청이 다시 연결한다.
 */
@Slf4j
@Component
public class RedisConnectionWarmup {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(1);

    private final StringRedisTemplate redis;
    private final boolean needed;
    private final Duration retryDelay;

    @Autowired
    public RedisConnectionWarmup(
            StringRedisTemplate redis,
            TokenAuthProperties tokenAuthProperties,
            @Value("${snowthing.rate-limit.store:mysql}") String rateLimitStore,
            @Value("${snowthing.cache.store:local}") String cacheStore,
            @Value("${snowthing.first-come.enabled:false}") boolean firstComeEnabled) {
        this(
                redis,
                tokenAuthProperties,
                rateLimitStore,
                RETRY_DELAY,
                "redis".equalsIgnoreCase(cacheStore) || firstComeEnabled);
    }

    /** 테스트가 대기 없이 돌도록 간격을 받는다. */
    RedisConnectionWarmup(
            StringRedisTemplate redis,
            TokenAuthProperties tokenAuthProperties,
            String rateLimitStore,
            Duration retryDelay) {
        this(redis, tokenAuthProperties, rateLimitStore, retryDelay, false);
    }

    private RedisConnectionWarmup(
            StringRedisTemplate redis,
            TokenAuthProperties tokenAuthProperties,
            String rateLimitStore,
            Duration retryDelay,
            boolean otherRedisFeature) {
        this.redis = redis;
        this.needed =
                tokenAuthProperties.enabled()
                        || "redis".equalsIgnoreCase(rateLimitStore)
                        || otherRedisFeature;
        this.retryDelay = retryDelay;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        if (!needed) {
            return;
        }
        // 첫 시도는 차가운 JVM이라 시간 제한(200ms)을 넘기 쉽다(12-11 운영에서 첫 시도 실패 확인). 1초 간격으로 몇 번 더 시도한다.
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                redis.execute((RedisCallback<String>) connection -> connection.ping());
                log.info("Redis 연결 준비 완료 (시도 {}회)", attempt);
                return;
            } catch (RuntimeException exception) {
                if (attempt == MAX_ATTEMPTS) {
                    log.warn(
                            "기동 시 Redis 연결 실패 ({}회 시도): {}",
                            attempt,
                            exception.getClass().getSimpleName());
                    return;
                }
                if (!sleep()) {
                    // 종료 중이면 남은 시도를 하지 않는다.
                    return;
                }
            }
        }
    }

    /** 기다렸으면 true, 인터럽트를 받았으면 플래그를 되살리고 false. */
    private boolean sleep() {
        try {
            Thread.sleep(retryDelay.toMillis());
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
