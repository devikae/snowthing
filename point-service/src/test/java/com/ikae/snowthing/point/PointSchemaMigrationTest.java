package com.ikae.snowthing.point;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * 포인트 마이그레이션 001을 information_schema로 확인한다. 테스트 컨텍스트가 뜰 때 이미 한 번 적용했으므로(application-test.yml), 여기서
 * 한 번 더 적용해 스키마와 데이터가 그대로인지 본다. 러너는 적용과 이력 기록 사이에 끊기면 같은 파일을 처음부터 다시 실행하므로 이 성질이 필요하다.
 */
@SpringBootTest
class PointSchemaMigrationTest {

    private static final String MIGRATION = "database/001_migration_point_schema.sql";
    private static final String TABLES =
            "('point_account', 'point_history', 'point_daily_accrual')";

    @Autowired private DataSource dataSource;
    @Autowired private JdbcClient jdbc;

    @Test
    @DisplayName("001을 다시 적용해도 열, 인덱스, 제약, 표 설정과 기존 행이 그대로다")
    void applyingMigrationAgainKeepsSchemaAndData() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql(
                        "INSERT INTO point_history (event_id, member_id, reason, amount, source_type,"
                                + " source_id, accrual_date, occurred_at, created_at) VALUES"
                                + " ('00000000-0000-0000-0000-000000000001', 1, 'COMMENT_CREATED', 10,"
                                + " 'COMMENT', 1, '2026-12-01', NOW(6), NOW(6))")
                .update();
        List<String> before = schemaSnapshot();

        new ResourceDatabasePopulator(new FileSystemResource(MIGRATION)).execute(dataSource);

        assertThat(schemaSnapshot()).isEqualTo(before);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM point_history").query(Long.class).single())
                .isEqualTo(1);
        jdbc.sql("DELETE FROM point_history").update();
    }

    @Test
    @DisplayName("세 표의 열 이름, 타입, NULL 허용이 설계 2장과 같다")
    void columnsMatchDesign() {
        assertThat(columns("point_account"))
                .containsExactly(
                        "member_id bigint NO",
                        "balance bigint NO",
                        "created_at datetime(6) NO",
                        "updated_at datetime(6) NO");
        assertThat(columns("point_history"))
                .containsExactly(
                        "history_id bigint NO auto_increment",
                        "event_id char(36) NO",
                        "member_id bigint NO",
                        "reason varchar(30) NO",
                        "amount int NO",
                        "source_type varchar(20) NO",
                        "source_id bigint NO",
                        "accrual_date date NO",
                        "occurred_at datetime(6) NO",
                        "created_at datetime(6) NO");
        assertThat(columns("point_daily_accrual"))
                .containsExactly("member_id bigint NO", "accrual_date date NO", "earned int NO");
    }

    @Test
    @DisplayName("기본 키, event_id 유니크, 조회 인덱스, 잔액 CHECK 제약이 있다")
    void keysIndexesAndConstraintsMatchDesign() {
        assertThat(
                        jdbc.sql(
                                        "SELECT CONCAT(TABLE_NAME, '.', INDEX_NAME, ' ', IF(NON_UNIQUE = 0,"
                                                + " 'unique', 'index'), ' ', GROUP_CONCAT(COLUMN_NAME ORDER BY"
                                                + " SEQ_IN_INDEX)) FROM information_schema.STATISTICS WHERE"
                                                + " TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN "
                                                + TABLES
                                                + " GROUP BY TABLE_NAME, INDEX_NAME, NON_UNIQUE")
                                .query(String.class)
                                .list())
                .containsExactlyInAnyOrder(
                        "point_account.PRIMARY unique member_id",
                        "point_daily_accrual.PRIMARY unique member_id,accrual_date",
                        "point_history.PRIMARY unique history_id",
                        "point_history.idx_point_history_member index member_id,history_id",
                        "point_history.idx_point_history_member_date index member_id,accrual_date",
                        "point_history.uk_point_history_event unique event_id");
        assertThat(
                        jdbc.sql(
                                        "SELECT CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS"
                                                + " WHERE CONSTRAINT_SCHEMA = DATABASE()"
                                                + " AND CONSTRAINT_NAME = 'chk_point_account_balance'")
                                .query(String.class)
                                .single())
                .contains("balance")
                .contains(">=")
                .contains("0");
        assertThat(
                        jdbc.sql(
                                        "SELECT CONCAT(TABLE_NAME, ' ', ENGINE, ' ', TABLE_COLLATION)"
                                                + " FROM information_schema.TABLES WHERE TABLE_SCHEMA ="
                                                + " DATABASE() AND TABLE_NAME IN "
                                                + TABLES
                                                + " ORDER BY TABLE_NAME")
                                .query(String.class)
                                .list())
                .containsExactly(
                        "point_account InnoDB utf8mb4_unicode_ci",
                        "point_daily_accrual InnoDB utf8mb4_unicode_ci",
                        "point_history InnoDB utf8mb4_unicode_ci");
    }

    private List<String> columns(String table) {
        return jdbc.sql(
                        "SELECT TRIM(CONCAT(COLUMN_NAME, ' ', COLUMN_TYPE, ' ', IS_NULLABLE, ' ', EXTRA))"
                                + " FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
                                + " AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION")
                .param(table)
                .query(String.class)
                .list();
    }

    /** 열, 인덱스, 제약, 표 설정을 한 줄씩 모은다. 두 번 적용 전후를 비교한다. */
    private List<String> schemaSnapshot() {
        String where = " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN " + TABLES;
        List<String> rows = new java.util.ArrayList<>();
        rows.addAll(
                jdbc.sql(
                                "SELECT CONCAT_WS('|', TABLE_NAME, ORDINAL_POSITION, COLUMN_NAME,"
                                        + " COLUMN_TYPE, IS_NULLABLE, IFNULL(COLUMN_DEFAULT, 'null'), EXTRA,"
                                        + " COLLATION_NAME, COLUMN_COMMENT) FROM information_schema.COLUMNS"
                                        + where
                                        + " ORDER BY TABLE_NAME, ORDINAL_POSITION")
                        .query(String.class)
                        .list());
        rows.addAll(
                jdbc.sql(
                                "SELECT CONCAT_WS('|', TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX, COLUMN_NAME,"
                                        + " NON_UNIQUE) FROM information_schema.STATISTICS"
                                        + where
                                        + " ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX")
                        .query(String.class)
                        .list());
        rows.addAll(
                jdbc.sql(
                                "SELECT CONCAT_WS('|', TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE)"
                                        + " FROM information_schema.TABLE_CONSTRAINTS"
                                        + where.replace("TABLE_SCHEMA", "CONSTRAINT_SCHEMA")
                                        + " ORDER BY TABLE_NAME, CONSTRAINT_NAME")
                        .query(String.class)
                        .list());
        rows.addAll(
                jdbc.sql(
                                "SELECT CONCAT_WS('|', TABLE_NAME, ENGINE, TABLE_COLLATION, TABLE_COMMENT)"
                                        + " FROM information_schema.TABLES"
                                        + where
                                        + " ORDER BY TABLE_NAME")
                        .query(String.class)
                        .list());
        return rows;
    }
}
