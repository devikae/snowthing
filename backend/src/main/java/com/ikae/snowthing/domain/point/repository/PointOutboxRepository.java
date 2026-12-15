package com.ikae.snowthing.domain.point.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * point_outbox 읽기와 쓰기. 회원 ID와 댓글 ID만 저장하고 본문, 닉네임, IP는 두지 않는다.
 *
 * <p>릴레이 결과 기록 메서드는 모두 조건부 갱신(CAS)이다. {@code status = 'PROCESSING' AND claim_token = ?}이 맞는 행만 바꾸고
 * 바뀐 행 수를 돌려준다. lease가 끝나 다른 워커가 다시 잡은 뒤 늦게 돌아온 워커는 0을 받는다(쪽지 메일 {@code DmMailOutboxRepository}와 같은
 * 방식).
 *
 * <p>시각은 모두 KST LocalDateTime이다. DATETIME은 {@code getObject(..., LocalDateTime.class)}로 읽어 JVM 시간대의
 * 영향을 받지 않는다.
 */
@Repository
public class PointOutboxRepository {

    private static final String OWNED =
            " WHERE outbox_id = :id AND status = 'PROCESSING' AND claim_token = :token";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public PointOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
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
        insertIfAbsent(eventId, eventType, memberId, commentId, payloadVersion, now, now);
    }

    /**
     * 사건 시각과 쓰는 시각이 다를 때 쓴다(IKA-232 출석 적립은 요청 시각을 잡아 두고 별도 스레드에서 쓴다). 트랜잭션 없이 불러도 된다. 문장 하나라 자동
     * 커밋으로 끝난다.
     */
    public void insertIfAbsent(
            String eventId,
            String eventType,
            long memberId,
            long commentId,
            int payloadVersion,
            LocalDateTime occurredAt,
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
                occurredAt,
                payloadVersion,
                now,
                now,
                now);
    }

    /**
     * lease가 끝난 PROCESSING 행을 PENDING으로 되돌린다. 워커가 SQS를 부르기 전에 멈췄는지 후에 멈췄는지 모르지만 다시 보낸다. 중복은 소비자가
     * 거른다. 쪽지 메일은 같은 상황을 UNKNOWN으로 두고 다시 보내지 않는다.
     */
    public int expireLeases(LocalDateTime now) {
        return jdbc.update(
                "UPDATE point_outbox SET status = 'PENDING', due_at = ?, lease_until = NULL,"
                        + " claim_token = NULL, last_error_code = 'LEASE_EXPIRED', updated_at = ?"
                        + " WHERE status = 'PROCESSING' AND lease_until <= ?",
                now,
                now,
                now);
    }

    /**
     * 보낼 때가 된 PENDING 행을 오래된 순으로 잠그고 PROCESSING으로 바꾼다. 트랜잭션 안에서 부른다. 다른 워커가 잠근 행은 기다리지 않고 건너뛴다(SKIP
     * LOCKED). attempts를 미리 올려 전송 도중 멈춰도 시도 횟수가 남는다.
     */
    public List<ClaimedRow> claim(
            LocalDateTime now, String token, LocalDateTime leaseUntil, int limit) {
        List<ClaimedRow> rows =
                jdbc.query(
                        "SELECT outbox_id, event_id, event_type, member_id, comment_id, occurred_at,"
                                + " payload_version, attempts FROM point_outbox"
                                + " WHERE status = 'PENDING' AND due_at <= ?"
                                + " ORDER BY due_at, outbox_id LIMIT ? FOR UPDATE SKIP LOCKED",
                        (rs, rowNum) ->
                                new ClaimedRow(
                                        rs.getLong("outbox_id"),
                                        rs.getString("event_id"),
                                        rs.getString("event_type"),
                                        rs.getLong("member_id"),
                                        rs.getLong("comment_id"),
                                        rs.getObject("occurred_at", LocalDateTime.class),
                                        rs.getInt("payload_version"),
                                        rs.getInt("attempts") + 1),
                        now,
                        limit);
        if (rows.isEmpty()) {
            return rows;
        }
        named.update(
                "UPDATE point_outbox SET status = 'PROCESSING', claim_token = :token,"
                        + " lease_until = :leaseUntil, attempts = attempts + 1, updated_at = :now"
                        + " WHERE outbox_id IN (:ids)",
                Map.of(
                        "token",
                        token,
                        "leaseUntil",
                        leaseUntil,
                        "now",
                        now,
                        "ids",
                        rows.stream().map(ClaimedRow::outboxId).toList()));
        return rows;
    }

    public int markSent(long outboxId, String token, String messageId, LocalDateTime now) {
        return named.update(
                "UPDATE point_outbox SET status = 'SENT', sqs_message_id = :messageId,"
                        + " lease_until = NULL, last_error_code = NULL, updated_at = :now"
                        + OWNED,
                Map.of("messageId", messageId, "now", now, "id", outboxId, "token", token));
    }

    public int markRetry(
            long outboxId, String token, LocalDateTime dueAt, String code, LocalDateTime now) {
        return named.update(
                "UPDATE point_outbox SET status = 'PENDING', due_at = :dueAt, lease_until = NULL,"
                        + " claim_token = NULL, last_error_code = :code, updated_at = :now"
                        + OWNED,
                Map.of("dueAt", dueAt, "code", code, "now", now, "id", outboxId, "token", token));
    }

    public int markFailed(long outboxId, String token, String code, LocalDateTime now) {
        return named.update(
                "UPDATE point_outbox SET status = 'FAILED', lease_until = NULL,"
                        + " last_error_code = :code, updated_at = :now"
                        + OWNED,
                Map.of("code", code, "now", now, "id", outboxId, "token", token));
    }

    /** 가장 오래 기다린 PENDING 행의 생성 시각. 전송 실패 로그에 나이를 함께 남겨 SQS 장애 길이를 보이게 한다. */
    public LocalDateTime oldestPendingCreatedAt() {
        return jdbc.query(
                "SELECT MIN(created_at) AS oldest FROM point_outbox WHERE status = 'PENDING'",
                rs -> rs.next() ? rs.getObject("oldest", LocalDateTime.class) : null);
    }

    /** 보관 기간이 지난 SENT 행을 지운다. FAILED는 남긴다. */
    public int purgeSent(LocalDateTime updatedBefore, int limit) {
        return jdbc.update(
                "DELETE FROM point_outbox WHERE status = 'SENT' AND updated_at < ?"
                        + " ORDER BY outbox_id LIMIT ?",
                updatedBefore,
                limit);
    }

    /** 선점한 행. attempts는 이번 시도를 포함한 값이다. */
    public record ClaimedRow(
            long outboxId,
            String eventId,
            String eventType,
            long memberId,
            long commentId,
            LocalDateTime occurredAt,
            int payloadVersion,
            int attempts) {}
}
