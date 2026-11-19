package com.ikae.snowthing.domain.avatar.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.ikae.snowthing.domain.avatar.catalog.AvatarCatalog;
import com.ikae.snowthing.domain.avatar.catalog.AvatarItem;
import com.ikae.snowthing.domain.avatar.catalog.AvatarItem.UnlockType;

import lombok.RequiredArgsConstructor;

/**
 * 옷장을 열 때 활동 수를 세서 조건을 채운 아이템을 지급한다. 글, 댓글, 카풀, 장터 코드에 이벤트를 붙이지 않기 위해 조회 시점에 판단한다. 기본 키 (member_id,
 * item_code)와 INSERT IGNORE로 동시 요청에도 한 번만 들어간다. 활동을 지워도 회수하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class AvatarUnlockService {
    private final AvatarCatalog catalog;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public Map<UnlockType, Integer> grant(Long memberId) {
        Map<UnlockType, Integer> progress = new EnumMap<>(UnlockType.class);
        LocalDateTime now = LocalDateTime.now(clock);
        for (AvatarItem item : catalog.items()) {
            if (item.free() || item.hidden()) continue;
            UnlockType type = item.unlock().type();
            int count = progress.computeIfAbsent(type, ignored -> count(type, memberId, now));
            if (count >= item.unlock().count()) {
                jdbc.update(
                        "INSERT IGNORE INTO member_avatar_item"
                                + " (member_id, item_code, acquired_at, source) VALUES (?, ?, ?, ?)",
                        memberId,
                        item.code(),
                        Timestamp.valueOf(now),
                        type.name());
            }
        }
        return progress;
    }

    private int count(UnlockType type, Long memberId, LocalDateTime now) {
        Integer count =
                switch (type) {
                    case POST_WRITTEN ->
                            jdbc.queryForObject(
                                    "SELECT COUNT(*) FROM post WHERE member_id = ? AND is_deleted = false",
                                    Integer.class,
                                    memberId);
                    case COMMENT_WRITTEN ->
                            jdbc.queryForObject(
                                    "SELECT COUNT(*) FROM comment WHERE member_id = ? AND is_deleted = false",
                                    Integer.class,
                                    memberId);
                        // 카풀에는 참여 완료 기록이 없어 출발 시각이 지난 본인 모집글 수로 센다.
                    case CARPOOL_POSTED ->
                            jdbc.queryForObject(
                                    "SELECT COUNT(*) FROM carpool_detail c JOIN post p ON p.post_id = c.post_id"
                                            + " WHERE p.member_id = ? AND p.is_deleted = false AND c.departure_at < ?",
                                    Integer.class,
                                    memberId,
                                    Timestamp.valueOf(now));
                    case MARKET_TRADE_COMPLETED ->
                            jdbc.queryForObject(
                                    "SELECT COUNT(*) FROM market_listing m JOIN post p ON p.post_id = m.post_id"
                                            + " WHERE p.member_id = ? AND p.is_deleted = false AND m.trade_status = 'SOLD'",
                                    Integer.class,
                                    memberId);
                    case RESORT_REPORT_WRITTEN ->
                            jdbc.queryForObject(
                                    "SELECT COUNT(*) FROM resort_report WHERE member_id = ? AND deleted_at IS NULL",
                                    Integer.class,
                                    memberId);
                };
        return count == null ? 0 : count;
    }
}
