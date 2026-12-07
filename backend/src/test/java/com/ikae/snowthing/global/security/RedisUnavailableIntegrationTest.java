package com.ikae.snowthing.global.security;

import static org.assertj.core.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.SessionRepository;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Store;

/**
 * Redis가 없는 주소를 가리켜도 앱이 뜨고, redis 저장소 플래그에서 속도 제한이 MySQL로 계속 걸리는지 본다. 세션이 Redis로 가지 않는지도 함께
 * 본다(IKA-133).
 */
@SpringBootTest(
        properties = {
            "spring.data.redis.port=1",
            "spring.data.redis.timeout=200ms",
            "spring.data.redis.connect-timeout=200ms",
            "snowthing.rate-limit.store=redis"
        })
class RedisUnavailableIntegrationTest {
    @Autowired SharedRequestLimiter limiter;
    @Autowired ApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    private final String prefix = "redis-down-" + UUID.randomUUID();

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM request_budget_window WHERE budget_key LIKE ?", prefix + "%");
    }

    @Test
    void sessionsStayInTheServletContainerNotRedis() {
        // Redis 연결 팩토리는 있다(속도 제한 저장소용).
        assertThat(context.getBeansOfType(RedisConnectionFactory.class)).isNotEmpty();
        // Spring Session이 켜지면 SessionRepository와 springSessionRepositoryFilter가 생긴다. 둘 다 없어야 세션이
        // Tomcat 메모리에 남는다.
        assertThat(context.getBeansOfType(SessionRepository.class)).isEmpty();
        assertThat(context.containsBean("springSessionRepositoryFilter")).isFalse();
    }

    @Test
    void deadRedisFallsBackToMysqlWithoutErrorsOrRepeatedTimeouts() {
        assertThat(limiter.store()).isEqualTo(Store.REDIS);
        var cap = List.of(new Limit(prefix + ":login", 2, Duration.ofMinutes(15)));

        assertThat(limiter.acquire(cap).allowed()).isTrue();
        long started = System.nanoTime();
        assertThat(limiter.acquire(cap).allowed()).isTrue();
        var denied = limiter.acquire(cap);
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();

        // 상한은 MySQL 표로 그대로 걸린다.
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isPositive();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT used_count FROM request_budget_window WHERE budget_key=?",
                                Integer.class,
                                prefix + ":login"))
                .isEqualTo(2);
        // 첫 실패 뒤에는 Redis를 건너뛰므로 두 호출이 Redis 시간 제한(200ms)을 기다리지 않는다.
        assertThat(elapsedMillis).isLessThan(200);

        assertThatCode(
                        () -> {
                            limiter.refund(prefix + ":login");
                            limiter.reset(prefix + ":login");
                        })
                .doesNotThrowAnyException();
    }
}
