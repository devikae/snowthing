package com.ikae.snowthing.domain.point.relay;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * 큐에 보낼 포인트 이벤트 한 건 (설계 8장). 본문은 point_outbox 컬럼에서 만들고 저장하지 않는다.
 *
 * <p>댓글 본문, 닉네임, 이메일, IP는 넣지 않는다. 큐와 DLQ는 사람이 콘솔에서 열어 볼 수 있는 곳이다.
 *
 * @param outboxId point_outbox.outbox_id. 배치 안에서 항목을 구분하는 데만 쓰고 본문에는 넣지 않는다
 * @param occurredAt point_outbox.occurred_at. KST로 저장된 값이다
 */
public record PointEventMessage(
        long outboxId,
        String eventId,
        String type,
        long memberId,
        long commentId,
        LocalDateTime occurredAt,
        int version) {

    private static final String DAILY_LOGIN = "DAILY_LOGIN";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * 예: {@code
     * {"version":1,"eventId":"...","type":"COMMENT_CREATED","memberId":1,"commentId":2,"occurredAt":"2026-12-04T10:00:00.123456+09:00"}}
     * 출석 적립은 commentId가 없다: {@code
     * {"version":1,"eventId":"...","type":"DAILY_LOGIN","memberId":1,"occurredAt":"2026-12-15T09:00:00.123456+09:00"}}
     */
    public String body() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", version);
        body.put("eventId", eventId);
        body.put("type", type);
        body.put("memberId", memberId);
        // 출석 적립(IKA-232)은 근거 댓글이 없다. point_outbox.comment_id에는 0이 들어 있고 본문에는 넣지 않는다.
        if (!DAILY_LOGIN.equals(type)) {
            body.put("commentId", commentId);
        }
        body.put(
                "occurredAt",
                occurredAt.atZone(KST).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        return JSON.writeValueAsString(body);
    }
}
