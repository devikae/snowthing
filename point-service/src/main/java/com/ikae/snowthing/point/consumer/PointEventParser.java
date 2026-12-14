package com.ikae.snowthing.point.consumer;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import com.ikae.snowthing.point.account.CommentAccrual;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 큐 메시지 본문(설계 8장)을 적립 요청으로 바꾼다. 모르는 필드는 무시한다. 필드 추가는 version을 올리지 않는 변경이기 때문이다.
 *
 * <p>처리할 수 없는 메시지는 {@link UnprocessableMessageException}을 던진다. 소비자는 그 메시지를 지우지 않아 받은 횟수가 5를 넘으면
 * SQS가 DLQ로 옮긴다.
 */
public final class PointEventParser {

    public static final int SUPPORTED_VERSION = 1;
    public static final String COMMENT_CREATED = "COMMENT_CREATED";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private PointEventParser() {}

    public static CommentAccrual parse(String body) {
        JsonNode root;
        try {
            root = JSON.readTree(body == null ? "" : body);
        } catch (JacksonException e) {
            throw new UnprocessableMessageException("INVALID_JSON", null);
        }
        if (root == null || !root.isObject()) {
            throw new UnprocessableMessageException("NOT_OBJECT", null);
        }
        String eventId = text(root, "eventId");
        JsonNode version = root.get("version");
        if (version == null || !version.isIntegralNumber()) {
            throw new UnprocessableMessageException("MISSING_VERSION", eventId);
        }
        if (version.asLong() != SUPPORTED_VERSION) {
            throw new UnprocessableMessageException("UNSUPPORTED_VERSION", eventId);
        }
        if (!COMMENT_CREATED.equals(text(root, "type"))) {
            throw new UnprocessableMessageException("UNSUPPORTED_TYPE", eventId);
        }
        UUID uuid;
        try {
            uuid = eventId == null ? null : UUID.fromString(eventId);
        } catch (IllegalArgumentException e) {
            uuid = null;
        }
        // UUID.fromString은 자릿수가 모자란 값도 받아 준다. 저장한 값과 같은 모양인지 다시 본다.
        if (uuid == null || !uuid.toString().equalsIgnoreCase(eventId)) {
            throw new UnprocessableMessageException("INVALID_EVENT_ID", eventId);
        }
        long memberId = positiveLong(root, "memberId", eventId);
        long commentId = positiveLong(root, "commentId", eventId);
        String occurredAtText = text(root, "occurredAt");
        OffsetDateTime occurredAt;
        try {
            occurredAt = occurredAtText == null ? null : OffsetDateTime.parse(occurredAtText);
        } catch (DateTimeParseException e) {
            occurredAt = null;
        }
        if (occurredAt == null) {
            throw new UnprocessableMessageException("INVALID_OCCURRED_AT", eventId);
        }
        return new CommentAccrual(uuid, memberId, commentId, occurredAt);
    }

    private static String text(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node != null && node.isString() ? node.asString() : null;
    }

    private static long positiveLong(JsonNode root, String field, String eventId) {
        JsonNode node = root.get(field);
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new UnprocessableMessageException("INVALID_" + field.toUpperCase(), eventId);
        }
        long value = node.asLong();
        if (value <= 0) {
            throw new UnprocessableMessageException("INVALID_" + field.toUpperCase(), eventId);
        }
        return value;
    }
}
