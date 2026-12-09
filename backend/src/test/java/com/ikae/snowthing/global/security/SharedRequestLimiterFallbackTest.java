package com.ikae.snowthing.global.security;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Decision;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Store;

/** 저장소 선택과 Redis 실패 시 MySQL 전환, 차단 기간(IKA-133). 시계를 직접 움직인다. */
class SharedRequestLimiterFallbackTest {
    private final RequestBudgetStore mysql = mock(RequestBudgetStore.class);
    private final RequestBudgetStore redis = mock(RequestBudgetStore.class);
    private final AtomicLong clock = new AtomicLong(1_000_000_000L);
    private final List<Limit> limits = List.of(new Limit("k", 1, Duration.ofMinutes(1)));

    private SharedRequestLimiter limiter(Store store) {
        return new SharedRequestLimiter(mysql, redis, store, clock::get);
    }

    @Test
    void mysqlFlagNeverCallsRedis() {
        when(mysql.acquire(any())).thenReturn(new Decision(true, 0));
        var limiter = limiter(Store.MYSQL);

        assertThat(limiter.acquire(limits).allowed()).isTrue();
        limiter.reset("k");
        limiter.refund("k");

        verifyNoInteractions(redis);
        verify(mysql).reset("k");
        verify(mysql).refund("k");
    }

    @Test
    void redisFlagUsesRedisWhileHealthy() {
        when(redis.acquire(any())).thenReturn(new Decision(true, 0));
        var limiter = limiter(Store.REDIS);

        assertThat(limiter.acquire(limits).allowed()).isTrue();
        limiter.reset("k");
        limiter.refund("k");

        verifyNoInteractions(mysql);
    }

    @Test
    void redisFailureFallsBackToMysqlAndSkipsRedisDuringBackoff() {
        when(redis.acquire(any())).thenThrow(new RedisConnectionFailureException("down"));
        when(mysql.acquire(any())).thenReturn(new Decision(true, 0), new Decision(true, 30, "k"));
        var limiter = limiter(Store.REDIS);

        assertThatCode(() -> assertThat(limiter.acquire(limits).allowed()).isTrue())
                .doesNotThrowAnyException();
        // 차단 기간 안에서는 Redis를 다시 부르지 않는다(시간 초과 지연을 매 요청에 더하지 않는다).
        var second = limiter.acquire(limits);
        limiter.reset("k");
        limiter.refund("k");

        assertThat(second.retryAfterSeconds()).isEqualTo(30);
        verify(redis, times(1)).acquire(any());
        verify(redis, never()).reset(any());
        verify(redis, never()).refund(any());
        verify(mysql, times(2)).acquire(any());
        verify(mysql).reset("k");
        verify(mysql).refund("k");
    }

    @Test
    void redisIsTriedAgainAfterBackoffAndUsedOnceItRecovers() {
        when(redis.acquire(any()))
                .thenThrow(new RedisConnectionFailureException("down"))
                .thenReturn(new Decision(true, 0));
        when(mysql.acquire(any())).thenReturn(new Decision(true, 0));
        var limiter = limiter(Store.REDIS);

        limiter.acquire(limits);
        clock.addAndGet(SharedRequestLimiter.REDIS_BACKOFF.toNanos() - 1);
        limiter.acquire(limits);
        verify(redis, times(1)).acquire(any());

        clock.addAndGet(1);
        limiter.acquire(limits);
        limiter.acquire(limits);

        verify(redis, times(3)).acquire(any());
        verify(mysql, times(2)).acquire(any());
    }

    @Test
    void resetAndRefundFailuresAlsoFallBack() {
        doThrow(new RedisConnectionFailureException("down")).when(redis).reset("k");
        var limiter = limiter(Store.REDIS);

        assertThatCode(() -> limiter.reset("k")).doesNotThrowAnyException();
        limiter.refund("k");

        verify(mysql).reset("k");
        verify(mysql).refund("k");
        verify(redis, never()).refund(any());
    }

    @Test
    void unknownStoreValueFailsAtStartup() {
        assertThat(Store.parse(" Redis ")).isEqualTo(Store.REDIS);
        assertThat(Store.parse("mysql")).isEqualTo(Store.MYSQL);
        assertThatThrownBy(() -> Store.parse("memcached"))
                .isInstanceOf(IllegalStateException.class);
    }
}
