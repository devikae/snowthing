package com.ikae.snowthing.domain.auth.partner.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * partner_webhook_outbox 읽기와 쓰기. 선점과 결과 기록은 포인트 릴레이({@code PointOutboxRepository})와 같다. 결과 기록은
 * {@code status = 'PROCESSING' AND claim_token = ?}이 맞는 행만 바꾸는 조건부 갱신이다.
 */
@Repository
public class PartnerWebhookOutboxRepository {

    private static final String OWNED =
            " WHERE outbox_id = :id AND status = 'PROCESSING' AND claim_token = :token";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public PartnerWebhookOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    /** 호출하는 쪽 트랜잭션 안에서 부른다. */
    public void insert(
            String eventId,
            String clientId,
            String eventType,
            String subject,
            LocalDateTime connectedAt,
            LocalDateTime now) {
        jdbc.update(
                "INSERT INTO partner_webhook_outbox (event_id, client_id, event_type, subject,"
                        + " connected_at, status, attempts, due_at, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)",
                eventId,
                clientId,
                eventType,
                subject,
                connectedAt,
                now,
                now,
                now);
    }

    /**
     * 다시 연결한 회원의 보내지 못한 알림(대기, 보내는 중)을 FAILED(SUPERSEDED)로 닫는다. 보내는 중이던 워커의 결과 기록은 상태가 바뀌어 영향 행 0으로
     * 끝나 재시도하지 않는다. 동의 트랜잭션 안에서 부른다.
     */
    public int supersede(String clientId, String subject, LocalDateTime now) {
        return jdbc.update(
                "UPDATE partner_webhook_outbox SET status = 'FAILED', lease_until = NULL,"
                        + " last_error_code = 'SUPERSEDED', updated_at = ?"
                        + " WHERE client_id = ? AND subject = ? AND status IN ('PENDING', 'PROCESSING')",
                now,
                clientId,
                subject);
    }

    /** lease가 끝난 PROCESSING 행을 PENDING으로 되돌려 다시 보낸다. 받는 쪽이 event_id로 중복을 거른다. */
    public int expireLeases(LocalDateTime now) {
        return jdbc.update(
                "UPDATE partner_webhook_outbox SET status = 'PENDING', due_at = ?,"
                        + " lease_until = NULL, claim_token = NULL,"
                        + " last_error_code = 'LEASE_EXPIRED', updated_at = ?"
                        + " WHERE status = 'PROCESSING' AND lease_until <= ?",
                now,
                now,
                now);
    }

    /** 보낼 때가 된 PENDING 행을 잠그고 PROCESSING으로 바꾼다. 트랜잭션 안에서 부른다. */
    public List<ClaimedRow> claim(
            LocalDateTime now, String token, LocalDateTime leaseUntil, int limit) {
        List<ClaimedRow> rows =
                jdbc.query(
                        "SELECT outbox_id, event_id, client_id, event_type, subject, connected_at,"
                                + " attempts"
                                + " FROM partner_webhook_outbox"
                                + " WHERE status = 'PENDING' AND due_at <= ?"
                                + " ORDER BY due_at, outbox_id LIMIT ? FOR UPDATE SKIP LOCKED",
                        (rs, rowNum) ->
                                new ClaimedRow(
                                        rs.getLong("outbox_id"),
                                        rs.getString("event_id"),
                                        rs.getString("client_id"),
                                        rs.getString("event_type"),
                                        rs.getString("subject"),
                                        rs.getObject("connected_at", LocalDateTime.class),
                                        rs.getInt("attempts") + 1),
                        now,
                        limit);
        if (rows.isEmpty()) {
            return rows;
        }
        named.update(
                "UPDATE partner_webhook_outbox SET status = 'PROCESSING', claim_token = :token,"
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

    /** 이 워커가 선점한 행이 아직 그대로인지. 다시 연결해 취소됐거나 lease가 끝나 다른 워커가 가져갔으면 false다. */
    public boolean isOwned(long outboxId, String token) {
        Integer count =
                named.queryForObject(
                        "SELECT COUNT(*) FROM partner_webhook_outbox" + OWNED,
                        Map.of("id", outboxId, "token", token),
                        Integer.class);
        return count != null && count > 0;
    }

    public int markSent(long outboxId, String token, LocalDateTime now) {
        return named.update(
                "UPDATE partner_webhook_outbox SET status = 'SENT', lease_until = NULL,"
                        + " last_error_code = NULL, updated_at = :now"
                        + OWNED,
                Map.of("now", now, "id", outboxId, "token", token));
    }

    public int markRetry(
            long outboxId, String token, LocalDateTime dueAt, String code, LocalDateTime now) {
        return named.update(
                "UPDATE partner_webhook_outbox SET status = 'PENDING', due_at = :dueAt,"
                        + " lease_until = NULL, claim_token = NULL, last_error_code = :code,"
                        + " updated_at = :now"
                        + OWNED,
                Map.of("dueAt", dueAt, "code", code, "now", now, "id", outboxId, "token", token));
    }

    public int markFailed(long outboxId, String token, String code, LocalDateTime now) {
        return named.update(
                "UPDATE partner_webhook_outbox SET status = 'FAILED', lease_until = NULL,"
                        + " last_error_code = :code, updated_at = :now"
                        + OWNED,
                Map.of("code", code, "now", now, "id", outboxId, "token", token));
    }

    /** 보관 기간이 지난 SENT 행을 지운다. FAILED는 운영 확인용으로 남긴다. */
    public int purgeSent(LocalDateTime updatedBefore, int limit) {
        return jdbc.update(
                "DELETE FROM partner_webhook_outbox WHERE status = 'SENT' AND updated_at < ?"
                        + " ORDER BY outbox_id LIMIT ?",
                updatedBefore,
                limit);
    }

    /** 선점한 행. attempts는 이번 시도를 포함한 값이다. */
    public record ClaimedRow(
            long outboxId,
            String eventId,
            String clientId,
            String eventType,
            String subject,
            LocalDateTime connectedAt,
            int attempts) {}
}
