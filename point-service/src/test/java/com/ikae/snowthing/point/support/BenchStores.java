package com.ikae.snowthing.point.support;

import java.time.Duration;

import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 스프링 컨텍스트 없이 포인트 시험 DB와 레디스에 붙는 연결 (IKA-232 성능 측정). 백엔드 support/BenchDb, StandaloneRedis와 같은 방식이다.
 *
 * <p>DB 주소는 SNOWTHING_POINT_BENCH_DB_URL이 있으면 그것을, 없으면 SNOWTHING_POINT_TEST_DB_URL을 쓴다. 다른 테스트가
 * point_history를 통째로 지우는 시험 스키마와 섞이지 않게, 측정은 따로 만든 스키마에서 돌리는 편이 낫다. 풀 크기는 운영 point-service와 같은 5다.
 */
public final class BenchStores implements AutoCloseable {

    public static final int POOL_SIZE = 5;

    private final HikariDataSource dataSource;
    private final JdbcClient jdbc;
    private final LettuceConnectionFactory factory;
    private final StringRedisTemplate redis;

    private BenchStores() {
        HikariConfig config = new HikariConfig();
        String benchUrl = System.getenv("SNOWTHING_POINT_BENCH_DB_URL");
        config.setJdbcUrl(
                benchUrl != null && !benchUrl.isBlank()
                        ? benchUrl
                        : System.getenv("SNOWTHING_POINT_TEST_DB_URL"));
        config.setUsername(System.getenv("SNOWTHING_POINT_TEST_DB_USERNAME"));
        config.setPassword(System.getenv("SNOWTHING_POINT_TEST_DB_PASSWORD"));
        config.setMaximumPoolSize(POOL_SIZE);
        config.setMinimumIdle(POOL_SIZE);
        config.setConnectionTimeout(30_000);
        dataSource = new HikariDataSource(config);
        jdbc = JdbcClient.create(dataSource);

        RedisStandaloneConfiguration redisConfig =
                new RedisStandaloneConfiguration(
                        env("SNOWTHING_TEST_REDIS_HOST", "localhost"),
                        Integer.parseInt(env("SNOWTHING_TEST_REDIS_PORT", "6379")));
        redisConfig.setPassword(
                RedisPassword.of(env("SNOWTHING_TEST_REDIS_PASSWORD", "snowthing_redis_local")));
        factory =
                new LettuceConnectionFactory(
                        redisConfig,
                        LettuceClientConfiguration.builder()
                                .commandTimeout(Duration.ofSeconds(2))
                                .build());
        factory.afterPropertiesSet();
        factory.start();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
    }

    public static BenchStores open() {
        return new BenchStores();
    }

    public HikariDataSource dataSource() {
        return dataSource;
    }

    public JdbcClient jdbc() {
        return jdbc;
    }

    public StringRedisTemplate redis() {
        return redis;
    }

    @Override
    public void close() {
        try {
            factory.destroy();
        } finally {
            dataSource.close();
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
