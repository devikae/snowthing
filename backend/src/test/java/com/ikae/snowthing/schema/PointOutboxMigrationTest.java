package com.ikae.snowthing.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * 071 point_outbox 마이그레이션 검사 (IKA-130). {@link MigrationSchemaValidationTest}처럼 마이그레이션 체인을 적용한
 * 스키마에서 {@code ./gradlew schemaValidate}로 돈다. 같은 컨텍스트가 ddl-auto=validate로 떠서 엔티티와 표가 맞는지도 함께 확인된다.
 *
 * <p>CI에서는 앞 단계가 071을 이미 적용했으므로, 여기서 두 번 더 실행해 오류가 없고 표 정의가 한 글자도 바뀌지 않는지 본다.
 */
@Tag("schema-validate")
@SpringBootTest(
        properties = {
            "spring.jpa.hibernate.ddl-auto=validate",
            "spring.sql.init.mode=never",
        })
class PointOutboxMigrationTest {

    private static final Path MIGRATION =
            Path.of("..", "database", "production", "071_migration_point_outbox.sql");

    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("071을 두 번 더 적용해도 오류가 없고 표 정의가 그대로다")
    void rerunKeepsSchemaIdentical() throws Exception {
        assertThat(Files.exists(MIGRATION)).isTrue();
        apply();
        String before = showCreateTable();

        apply();
        apply();

        assertThat(showCreateTable()).isEqualTo(before);
    }

    @Test
    @DisplayName("event_id에 유니크 키, 릴레이 선점용 (status, due_at, outbox_id) 인덱스, 상태 CHECK가 있다")
    void keysAndIndexes() throws Exception {
        apply();

        List<Map<String, Object>> indexes =
                jdbc.queryForList(
                        "SELECT index_name, non_unique, column_name, seq_in_index"
                                + " FROM information_schema.statistics"
                                + " WHERE table_schema = DATABASE() AND table_name = 'point_outbox'"
                                + " ORDER BY index_name, seq_in_index");
        assertThat(columnsOf(indexes, "uk_point_outbox_event")).containsExactly("event_id");
        assertThat(nonUnique(indexes, "uk_point_outbox_event")).isZero();
        assertThat(columnsOf(indexes, "idx_point_outbox_due"))
                .containsExactly("status", "due_at", "outbox_id");
        assertThat(columnsOf(indexes, "PRIMARY")).containsExactly("outbox_id");

        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM information_schema.table_constraints"
                                        + " WHERE table_schema = DATABASE()"
                                        + " AND table_name = 'point_outbox'"
                                        + " AND constraint_name = 'chk_point_outbox_status'"
                                        + " AND constraint_type = 'CHECK'",
                                Integer.class))
                .isEqualTo(1);

        Map<String, Object> eventId =
                jdbc.queryForMap(
                        "SELECT column_type, is_nullable FROM information_schema.columns"
                                + " WHERE table_schema = DATABASE() AND table_name = 'point_outbox'"
                                + " AND column_name = 'event_id'");
        assertThat(eventId.get("column_type")).isEqualTo("char(36)");
        assertThat(eventId.get("is_nullable")).isEqualTo("NO");
    }

    private void apply() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new FileSystemResource(MIGRATION));
        }
    }

    private String showCreateTable() {
        return jdbc.queryForMap("SHOW CREATE TABLE point_outbox").get("Create Table").toString();
    }

    private static List<Object> columnsOf(List<Map<String, Object>> indexes, String name) {
        return indexes.stream()
                .filter(row -> name.equals(value(row, "index_name")))
                .map(row -> value(row, "column_name"))
                .toList();
    }

    private static long nonUnique(List<Map<String, Object>> indexes, String name) {
        return indexes.stream()
                .filter(row -> name.equals(value(row, "index_name")))
                .map(row -> ((Number) value(row, "non_unique")).longValue())
                .findFirst()
                .orElseThrow();
    }

    /** information_schema 열 이름은 MySQL 8에서 대문자로 돌아온다. 대소문자를 가리지 않고 찾는다. */
    private static Object value(Map<String, Object> row, String key) {
        return row.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(key))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }
}
