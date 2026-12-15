package com.ikae.snowthing.support;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 스프링 컨텍스트 없이 테스트 MySQL에 붙는 커넥션 풀 (IKA-231 성능 측정). 주소는 application.yml(test)과 같은 환경 변수를 읽는다. 풀 크기는
 * 운영과 같은 20이 기본이다.
 */
public final class BenchDb implements AutoCloseable {

    public static final int PROD_POOL_SIZE = 20;

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;

    private BenchDb(int poolSize) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(System.getenv("SNOWTHING_TEST_DB_URL"));
        config.setUsername(System.getenv("SNOWTHING_TEST_DB_USERNAME"));
        config.setPassword(System.getenv("SNOWTHING_TEST_DB_PASSWORD"));
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(poolSize);
        config.setConnectionTimeout(30_000);
        dataSource = new HikariDataSource(config);
        jdbc = new JdbcTemplate(dataSource);
    }

    public static BenchDb open() {
        return new BenchDb(PROD_POOL_SIZE);
    }

    public DataSource dataSource() {
        return dataSource;
    }

    public JdbcTemplate jdbc() {
        return jdbc;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
