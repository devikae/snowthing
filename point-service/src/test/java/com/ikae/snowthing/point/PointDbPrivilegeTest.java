package com.ikae.snowthing.point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 포인트 계정이 메인 스키마(snowthing)를 읽지 못하는지 확인한다(설계 D-3, 스키마와 계정으로 경계를 만든다).
 *
 * <p>테스트 DB 계정(SNOWTHING_POINT_TEST_DB_USERNAME)이 포인트 계정이어야 의미가 있다. 로컬은 scripts/local-point-db.sh가
 * 만든 snowpoint, CI는 MySQL 서비스의 MYSQL_USER다. root로 돌리면 이 테스트가 실패한다. 운영 스키마(snowthing_point)에 DDL 권한이
 * 없는지는 scripts/local-point-db.sh 끝의 점검이 본다.
 */
@SpringBootTest
class PointDbPrivilegeTest {

    @Autowired private JdbcClient jdbc;

    @Test
    @DisplayName("포인트 계정은 메인 스키마를 볼 수도 읽을 수도 없다")
    void pointUserCannotReadMainSchema() {
        // 권한이 없는 스키마는 information_schema에서도 보이지 않는다.
        assertThat(
                        jdbc.sql(
                                        "SELECT COUNT(*) FROM information_schema.SCHEMATA"
                                                + " WHERE SCHEMA_NAME = 'snowthing'")
                                .query(Long.class)
                                .single())
                .isZero();

        assertThatThrownBy(
                        () ->
                                jdbc.sql("SELECT COUNT(*) FROM snowthing.member")
                                        .query(Long.class)
                                        .single())
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining("denied");
    }
}
