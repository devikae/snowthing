package com.ikae.snowthing.point.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.ikae.snowthing.point.account.AccrualRequest;
import com.ikae.snowthing.point.account.CommentAccrual;
import com.ikae.snowthing.point.account.LoginAccrual;

/** 메시지 형식(설계 8장) 해석. 처리할 수 없는 메시지는 이유 코드와 함께 거절한다. */
class PointEventParserTest {

    private static final String EVENT_ID = "6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f";

    static String message(
            String version,
            String eventId,
            String type,
            String member,
            String comment,
            String occurredAt) {
        return "{\"version\":"
                + version
                + ",\"eventId\":"
                + eventId
                + ",\"type\":"
                + type
                + ",\"memberId\":"
                + member
                + ",\"commentId\":"
                + comment
                + ",\"occurredAt\":"
                + occurredAt
                + "}";
    }

    private static String valid() {
        return message(
                "1",
                "\"" + EVENT_ID + "\"",
                "\"COMMENT_CREATED\"",
                "123",
                "456",
                "\"2026-11-30T23:10:00.123456+09:00\"");
    }

    @Test
    @DisplayName("설계 8장 형식을 적립 요청으로 바꾼다")
    void parsesValidMessage() {
        CommentAccrual accrual = PointEventParser.parse(valid());

        assertThat(accrual.eventId()).isEqualTo(UUID.fromString(EVENT_ID));
        assertThat(accrual.memberId()).isEqualTo(123);
        assertThat(accrual.commentId()).isEqualTo(456);
        assertThat(accrual.occurredAt())
                .isEqualTo(OffsetDateTime.parse("2026-11-30T23:10:00.123456+09:00"));
    }

    @Test
    @DisplayName("모르는 필드는 무시한다. 필드 추가는 version을 올리지 않는 변경이다")
    void ignoresUnknownFields() {
        String body = valid().replace("}", ",\"extra\":{\"a\":1}}");

        assertThat(PointEventParser.parse(body).memberId()).isEqualTo(123);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            value = {
                "JSON 아님 | not-json | INVALID_JSON",
                "배열 | [1,2] | NOT_OBJECT",
                "모르는 버전 | {\"version\":99,\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_CREATED\",\"memberId\":1,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | UNSUPPORTED_VERSION",
                "버전 없음 | {\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_CREATED\",\"memberId\":1,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | MISSING_VERSION",
                "버전이 문자열 | {\"version\":\"1\",\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_CREATED\",\"memberId\":1,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | MISSING_VERSION",
                "모르는 종류 | {\"version\":1,\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_REMOVED\",\"memberId\":1,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | UNSUPPORTED_TYPE",
                "eventId 없음 | {\"version\":1,\"type\":\"COMMENT_CREATED\",\"memberId\":1,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | INVALID_EVENT_ID",
                "eventId 모양이 다름 | {\"version\":1,\"eventId\":\"1-2-3-4-5\",\"type\":\"COMMENT_CREATED\",\"memberId\":1,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | INVALID_EVENT_ID",
                "memberId 0 | {\"version\":1,\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_CREATED\",\"memberId\":0,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | INVALID_MEMBERID",
                "memberId 문자열 | {\"version\":1,\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_CREATED\",\"memberId\":\"1\",\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | INVALID_MEMBERID",
                "commentId 소수 | {\"version\":1,\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_CREATED\",\"memberId\":1,\"commentId\":2.5,\"occurredAt\":\"2026-11-30T23:10:00+09:00\"} | INVALID_COMMENTID",
                "시각에 오프셋 없음 | {\"version\":1,\"eventId\":\"6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f\",\"type\":\"COMMENT_CREATED\",\"memberId\":1,\"commentId\":2,\"occurredAt\":\"2026-11-30T23:10:00\"} | INVALID_OCCURRED_AT",
            })
    @DisplayName("처리할 수 없는 메시지는 이유 코드와 함께 거절한다")
    void rejectsUnprocessable(String name, String body, String reason) {
        assertThatThrownBy(() -> PointEventParser.parse(body))
                .isInstanceOf(UnprocessableMessageException.class)
                .satisfies(
                        e ->
                                assertThat(((UnprocessableMessageException) e).reason())
                                        .isEqualTo(reason));
    }

    @Test
    @DisplayName("읽을 수 있었던 eventId는 거절 예외에 담아 로그에서 추적할 수 있게 한다")
    void keepsEventIdWhenReadable() {
        String body = valid().replace("\"version\":1", "\"version\":99");

        assertThatThrownBy(() -> PointEventParser.parse(body))
                .isInstanceOf(UnprocessableMessageException.class)
                .satisfies(
                        e ->
                                assertThat(((UnprocessableMessageException) e).eventId())
                                        .isEqualTo(EVENT_ID));
    }

    // IKA-232 하루 첫 로그인. eventId는 DAILY_LOGIN:{memberId}:{KST 날짜}의 이름 기반 UUID다.
    private static final String LOGIN_EVENT_ID = "f2b1744a-21ad-3b7b-b6c0-aac926e7b185";

    private static String login(String eventId, String occurredAt) {
        return "{\"version\":1,\"eventId\":\""
                + eventId
                + "\",\"type\":\"DAILY_LOGIN\",\"memberId\":132,\"occurredAt\":\""
                + occurredAt
                + "\"}";
    }

    @Test
    @DisplayName("DAILY_LOGIN은 commentId 없이 출석 요청이 된다")
    void parsesDailyLogin() {
        AccrualRequest request =
                PointEventParser.parseEvent(login(LOGIN_EVENT_ID, "2026-12-15T09:00:00+09:00"));

        assertThat(request).isInstanceOf(LoginAccrual.class);
        assertThat(request.memberId()).isEqualTo(132);
        assertThat(((LoginAccrual) request).loginDate()).hasToString("2026-12-15");
    }

    @Test
    @DisplayName("DAILY_LOGIN의 eventId가 회원과 날짜에서 정해진 값이 아니면 처리 불가다")
    void rejectsLoginWithForeignEventId() {
        // 같은 ID라도 날짜가 다르면(KST 다음 날) 맞지 않는다.
        assertThatThrownBy(
                        () ->
                                PointEventParser.parseEvent(
                                        login(LOGIN_EVENT_ID, "2026-12-16T00:00:00+09:00")))
                .isInstanceOf(UnprocessableMessageException.class)
                .satisfies(
                        e ->
                                assertThat(((UnprocessableMessageException) e).reason())
                                        .isEqualTo("INVALID_EVENT_ID"));
        assertThatThrownBy(
                        () ->
                                PointEventParser.parseEvent(
                                        login(EVENT_ID, "2026-12-15T09:00:00+09:00")))
                .isInstanceOf(UnprocessableMessageException.class);
    }

    @Test
    @DisplayName("댓글 전용 parse는 DAILY_LOGIN을 받지 않는다")
    void commentOnlyParseRejectsLogin() {
        assertThatThrownBy(
                        () ->
                                PointEventParser.parse(
                                        login(LOGIN_EVENT_ID, "2026-12-15T09:00:00+09:00")))
                .isInstanceOf(UnprocessableMessageException.class)
                .satisfies(
                        e ->
                                assertThat(((UnprocessableMessageException) e).reason())
                                        .isEqualTo("UNSUPPORTED_TYPE"));
    }
}
