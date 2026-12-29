package com.ikae.snowthing.support;

import java.time.Duration;

import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 스프링 컨텍스트(MySQL) 없이 레디스만 쓰는 테스트용 연결 (IKA-231). 주소는 application-test.yml과 같은 환경 변수를 읽는다.
 *
 * <p>다 쓰면 {@link #close()}로 연결을 닫는다.
 */
public final class StandaloneRedis implements AutoCloseable {

    private final LettuceConnectionFactory factory;
    private final StringRedisTemplate template;

    private StandaloneRedis(int port, Duration timeout) {
        RedisStandaloneConfiguration config =
                new RedisStandaloneConfiguration(
                        env("SNOWTHING_TEST_REDIS_HOST", "localhost"), port);
        config.setPassword(
                RedisPassword.of(env("SNOWTHING_TEST_REDIS_PASSWORD", "snowthing_redis_local")));
        LettuceClientConfiguration client =
                LettuceClientConfiguration.builder().commandTimeout(timeout).build();
        factory = new LettuceConnectionFactory(config, client);
        factory.afterPropertiesSet();
        factory.start();
        template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
    }

    /** 테스트 레디스. */
    public static StandaloneRedis open() {
        return new StandaloneRedis(
                Integer.parseInt(env("SNOWTHING_TEST_REDIS_PORT", "6379")), Duration.ofSeconds(2));
    }

    /** 아무것도 듣지 않는 포트. 레디스 장애를 흉내 낸다. */
    public static StandaloneRedis unreachable() {
        return new StandaloneRedis(1, Duration.ofMillis(200));
    }

    public StringRedisTemplate template() {
        return template;
    }

    @Override
    public void close() {
        factory.destroy();
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
