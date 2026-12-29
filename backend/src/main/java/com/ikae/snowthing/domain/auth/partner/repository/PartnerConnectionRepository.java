package com.ikae.snowthing.domain.auth.partner.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * partner_connection 읽기와 쓰기. 동의는 INSERT ... ON DUPLICATE KEY UPDATE 한 문장이라 같은 회원이 동시에 두 번 동의해도 행이
 * 하나다. 시각은 KST LocalDateTime이다.
 */
@Repository
public class PartnerConnectionRepository {

    private final JdbcTemplate jdbc;

    public PartnerConnectionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 동의를 남긴다. 처음이면 subject를 저장하고, 이미 행이 있으면 저장된 subject를 그대로 두고 동의 시각과 항목만 바꾸고 끊긴 표시를 지운다.
     *
     * <p>동의 시각은 파트너에 connectedAt(epoch 밀리초)으로 나가는 연결 세대다. 같은 밀리초에 다시 동의해도 세대가 커지도록 이전 값보다 최소 1밀리초
     * 뒤로 둔다.
     */
    public void upsertConsent(
            long memberId, String clientId, String subject, String scope, LocalDateTime now) {
        jdbc.update(
                "INSERT INTO partner_connection (member_id, client_id, subject, scope,"
                        + " consented_at, revoked_at, revoke_reason, created_at, updated_at) VALUES (?,"
                        + " ?, ?, ?, ?, NULL, NULL, ?, ?) ON DUPLICATE KEY UPDATE scope ="
                        + " VALUES(scope), consented_at = GREATEST(VALUES(consented_at), consented_at +"
                        + " INTERVAL 1000 MICROSECOND), revoked_at = NULL,"
                        + " revoke_reason = NULL, updated_at = VALUES(updated_at)",
                memberId,
                clientId,
                subject,
                scope,
                now,
                now,
                now);
    }

    /** 연결 중인 동의의 subject. */
    public Optional<String> findActiveSubject(long memberId, String clientId) {
        return jdbc
                .query(
                        "SELECT subject FROM partner_connection"
                                + " WHERE member_id = ? AND client_id = ? AND revoked_at IS NULL",
                        (rs, rowNum) -> rs.getString("subject"),
                        memberId,
                        clientId)
                .stream()
                .findFirst();
    }

    /** 연결 중인 동의 하나. */
    public Optional<ActiveConnection> findActive(long memberId, String clientId) {
        return jdbc
                .query(
                        "SELECT partner_connection_id, client_id, subject, consented_at"
                                + " FROM partner_connection"
                                + " WHERE member_id = ? AND client_id = ? AND revoked_at IS NULL",
                        (rs, rowNum) ->
                                new ActiveConnection(
                                        rs.getLong("partner_connection_id"),
                                        rs.getString("client_id"),
                                        rs.getString("subject"),
                                        rs.getObject("consented_at", LocalDateTime.class)),
                        memberId,
                        clientId)
                .stream()
                .findFirst();
    }

    /** 연결 중인 동의를 최근 동의 순으로. 같은 시각이면 ID 순이다. */
    public List<ActiveConnection> findActive(long memberId) {
        return jdbc.query(
                "SELECT partner_connection_id, client_id, subject, consented_at"
                        + " FROM partner_connection WHERE member_id = ? AND revoked_at IS NULL"
                        + " ORDER BY consented_at DESC, partner_connection_id DESC",
                (rs, rowNum) ->
                        new ActiveConnection(
                                rs.getLong("partner_connection_id"),
                                rs.getString("client_id"),
                                rs.getString("subject"),
                                rs.getObject("consented_at", LocalDateTime.class)),
                memberId);
    }

    /** 연결 중인 행을 잠근다. 같은 연결을 두 번 끊어 알림이 두 번 쌓이지 않게 한다. 트랜잭션 안에서 부른다. */
    public List<ActiveConnection> lockActive(long memberId) {
        return jdbc.query(
                "SELECT partner_connection_id, client_id, subject, consented_at"
                        + " FROM partner_connection WHERE member_id = ? AND revoked_at IS NULL"
                        + " ORDER BY partner_connection_id FOR UPDATE",
                (rs, rowNum) ->
                        new ActiveConnection(
                                rs.getLong("partner_connection_id"),
                                rs.getString("client_id"),
                                rs.getString("subject"),
                                rs.getObject("consented_at", LocalDateTime.class)),
                memberId);
    }

    public int revoke(long connectionId, String reason, LocalDateTime now) {
        return jdbc.update(
                "UPDATE partner_connection SET revoked_at = ?, revoke_reason = ?, updated_at = ?"
                        + " WHERE partner_connection_id = ? AND revoked_at IS NULL",
                now,
                reason,
                now,
                connectionId);
    }

    /** 파트너가 준 가명 ID로 연결 중인 회원을 찾는다(IKA-234). subject는 utf8mb4_bin이라 대소문자까지 같아야 한다. */
    public Optional<SubjectConnection> findActiveBySubject(String clientId, String subject) {
        return jdbc
                .query(
                        "SELECT member_id, scope FROM partner_connection"
                                + " WHERE client_id = ? AND subject = ? AND revoked_at IS NULL",
                        (rs, rowNum) ->
                                new SubjectConnection(
                                        rs.getLong("member_id"), rs.getString("scope")),
                        clientId,
                        subject)
                .stream()
                .findFirst();
    }

    public record SubjectConnection(long memberId, String scope) {
        public boolean allows(String item) {
            return scope != null && java.util.Arrays.asList(scope.split(" ")).contains(item);
        }
    }

    public record ActiveConnection(
            long id, String clientId, String subject, LocalDateTime consentedAt) {}
}
