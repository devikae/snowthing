package com.ikae.snowthing.point.account;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/**
 * 하루 첫 로그인(출석) 적립 요청 (IKA-232, 설계 047_point_ranking/ADR-4702).
 *
 * <p>eventId는 회원과 KST 날짜에서 정해지는 이름 기반 UUID여야 한다({@link #eventIdFor}). 백엔드 서버 여러 대가 같은 날 같은 회원을 따로
 * 적재해도 같은 ID가 되어 point_history.event_id UNIQUE가 두 번째를 막는다. 그래서 하루 한 번은 DB 제약이 지킨다. 다른 모양의 ID는 소비자가
 * 처리 불가로 본다(PointEventParser).
 *
 * @param eventId 사건 ID. {@code eventIdFor(memberId, occurredAt의 KST 날짜)}와 같아야 한다. 다르면 만들 수 없다
 * @param memberId 메인 DB member_id
 * @param occurredAt 그날 처음 인증된 요청을 받은 시각
 */
public record LoginAccrual(UUID eventId, long memberId, OffsetDateTime occurredAt)
        implements AccrualRequest {

    public static final String TYPE = "DAILY_LOGIN";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public LoginAccrual {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (memberId <= 0) {
            throw new IllegalArgumentException("memberId must be positive");
        }
        LocalDate date = occurredAt.atZoneSameInstant(KST).toLocalDate();
        if (!eventId.equals(eventIdFor(memberId, date))) {
            // 다른 모양의 ID를 받으면 같은 날 두 번 적립될 수 있다. 하루 한 번을 DB 제약에 맡기려면 ID가 날짜에서 정해져야 한다.
            throw new IllegalArgumentException(
                    "eventId must be derived from memberId and KST date");
        }
    }

    /** 회원과 사건 시각으로 요청을 만든다. eventId는 그날의 이름 기반 UUID다. */
    public static LoginAccrual of(long memberId, OffsetDateTime occurredAt) {
        return new LoginAccrual(
                eventIdFor(memberId, occurredAt.atZoneSameInstant(KST).toLocalDate()),
                memberId,
                occurredAt);
    }

    /** 출석 날짜. 하루 한 번의 기준이고 occurredAt의 KST 날짜다. */
    public LocalDate loginDate() {
        return occurredAt.atZoneSameInstant(KST).toLocalDate();
    }

    /**
     * 백엔드 PointOutboxWriter.dailyLoginEventId와 같은 계산이다. 이름은 {@code
     * DAILY_LOGIN:{memberId}:{yyyy-MM-dd}}다. 두 앱의 테스트가 같은 고정 값을 확인한다(계약 테스트).
     */
    public static UUID eventIdFor(long memberId, LocalDate date) {
        return UUID.nameUUIDFromBytes(
                (TYPE + ":" + memberId + ":" + date).getBytes(StandardCharsets.UTF_8));
    }
}
