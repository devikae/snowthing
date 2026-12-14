package com.ikae.snowthing.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.ikae.snowthing.global.security.token.TokenAuthProperties;

class RedisConnectionWarmupTest {

    @Test
    @DisplayName("첫 연결이 실패하면 다시 시도하고, 성공하면 멈춘다")
    @SuppressWarnings("unchecked")
    void retriesUntilConnected() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisCallback.class)))
                .thenThrow(new RedisConnectionFailureException("cold"))
                .thenReturn("PONG");

        new RedisConnectionWarmup(redis, properties(true), "mysql", Duration.ZERO).warmUp();

        verify(redis, times(2)).execute(any(RedisCallback.class));
    }

    @Test
    @DisplayName("계속 실패해도 5번에서 멈추고 예외를 던지지 않는다")
    @SuppressWarnings("unchecked")
    void givesUpAfterMaxAttempts() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisCallback.class)))
                .thenThrow(new RedisConnectionFailureException("down"));

        new RedisConnectionWarmup(redis, properties(false), "redis", Duration.ZERO).warmUp();

        verify(redis, times(5)).execute(any(RedisCallback.class));
    }

    @Test
    @DisplayName("기다리는 중 인터럽트를 받으면 남은 시도를 하지 않고 인터럽트 표시를 남긴다")
    @SuppressWarnings("unchecked")
    void stopsOnInterrupt() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisCallback.class)))
                .thenThrow(new RedisConnectionFailureException("down"));
        Thread.currentThread().interrupt();
        try {
            new RedisConnectionWarmup(redis, properties(true), "mysql", Duration.ofSeconds(1))
                    .warmUp();

            verify(redis, times(1)).execute(any(RedisCallback.class));
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("토큰과 Redis 속도 제한이 모두 꺼져 있으면 Redis를 부르지 않는다")
    @SuppressWarnings("unchecked")
    void skipsWhenNotNeeded() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);

        new RedisConnectionWarmup(redis, properties(false), "mysql", Duration.ZERO).warmUp();

        verify(redis, never()).execute(any(RedisCallback.class));
    }

    private static TokenAuthProperties properties(boolean enabled) {
        return new TokenAuthProperties(
                enabled,
                "",
                "",
                true,
                "snowthing",
                "snowthing-api",
                Duration.ofMinutes(15),
                Duration.ofDays(30),
                Duration.ofMinutes(60),
                Duration.ofHours(8),
                Duration.ofSeconds(60),
                "SNOWTHING_ACCESS",
                "SNOWTHING_REFRESH",
                "/api/v1/auth/refresh");
    }
}
