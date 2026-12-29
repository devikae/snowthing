package com.ikae.snowthing.domain.firstcome.stream;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

/**
 * 스트림 항목 하나 = 당첨 한 건 (IKA-231).
 *
 * @param wonAtEpochMillis 레디스 서버 시계로 잰 당첨 시각
 * @param entryId 스트림 항목 ID. 어느 항목에서 온 기록인지 남겨 둔다
 */
public record FirstComeWin(
        long eventId, long memberId, int rank, long wonAtEpochMillis, String entryId) {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /** 필드가 빠졌거나 숫자가 아니면 IllegalArgumentException. */
    public static FirstComeWin parse(String entryId, Map<?, ?> fields) {
        return new FirstComeWin(
                number(fields, "eventId"),
                number(fields, "memberId"),
                Math.toIntExact(number(fields, "rank")),
                number(fields, "wonAt"),
                entryId);
    }

    public LocalDateTime wonAt() {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(wonAtEpochMillis), KST);
    }

    private static long number(Map<?, ?> fields, String name) {
        Object value = fields.get(name);
        if (value == null) {
            throw new IllegalArgumentException("missing field " + name);
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("bad field " + name, exception);
        }
    }
}
