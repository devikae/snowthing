package com.ikae.snowthing.domain.point.repository;

import java.time.LocalDateTime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** point_outbox 쓰기. 회원 ID와 댓글 ID만 저장하고 본문, 닉네임, IP는 두지 않는다. */
@Repository
public class PointOutboxRepository {

    private final JdbcTemplate jdbc;

    public PointOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 호출하는 쪽 트랜잭션 안에서 부른다. 같은 eventId 행이 이미 있으면 아무것도 하지 않는다(uk_point_outbox_event). 기존 행의 상태와 시각도
     * 바꾸지 않는다.
     */
    public void insertIfAbsent(
            String eventId,
            String eventType,
            long memberId,
            long commentId,
            int payloadVersion,
            LocalDateTime now) {
        jdbc.update(
                "INSERT INTO point_outbox (event_id, event_type, member_id, comment_id, occurred_at,"
                        + " payload_version, status, attempts, due_at, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)"
                        + " ON DUPLICATE KEY UPDATE event_id = event_id",
                eventId,
                eventType,
                memberId,
                commentId,
                now,
                payloadVersion,
                now,
                now,
                now);
    }
}
