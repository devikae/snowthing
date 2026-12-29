package com.ikae.snowthing.point.ranking;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 랭킹 테스트 공통. 공유 레디스를 쓰므로 자기 접두사 키만 지우고 FLUSH는 하지 않는다. */
final class RankingTestSupport {

    static final String PREFIX = "test:ika232:ranking:";

    private RankingTestSupport() {}

    static void deleteKeys(StringRedisTemplate redis, String prefix) {
        List<String> keys = new ArrayList<>();
        try (Cursor<String> cursor =
                redis.scan(ScanOptions.scanOptions().match(prefix + "*").count(500).build())) {
            cursor.forEachRemaining(keys::add);
        }
        if (!keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    /** 적립 트랜잭션을 거치지 않고 내역 한 행을 넣는다. DB 집계 규칙을 확인할 때 쓴다. */
    static void insertHistory(
            JdbcClient jdbc, long memberId, int amount, LocalDateTime occurredAt) {
        jdbc.sql(
                        """
                        INSERT INTO point_history (event_id, member_id, reason, amount, source_type, source_id,
                                                   accrual_date, occurred_at, created_at)
                        VALUES (?, ?, 'COMMENT_CREATED', ?, 'COMMENT', 1, ?, ?, NOW(6))
                        """)
                .params(
                        UUID.randomUUID().toString(),
                        memberId,
                        amount,
                        occurredAt.toLocalDate(),
                        occurredAt)
                .update();
    }
}
