package com.ikae.snowthing.point.ranking;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;

/**
 * 랭킹의 한 주. 월요일 0시(KST)에 시작해 다음 월요일 0시 직전에 끝난다.
 *
 * <p>적립이 어느 주에 들어가는지는 처리 시각이 아니라 사건 시각(occurredAt)으로 정한다. 일요일 밤에 쓴 댓글이 월요일에 처리되어도 지난주 점수다.
 *
 * @param start 주의 첫날(월요일)
 */
public record RankingWeek(LocalDate start) {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final long SECONDS_PER_WEEK = Duration.ofDays(7).toSeconds();

    public RankingWeek {
        Objects.requireNonNull(start, "start");
        if (start.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("week must start on Monday: " + start);
        }
    }

    public static RankingWeek containing(Instant instant) {
        LocalDate date = instant.atZone(KST).toLocalDate();
        return new RankingWeek(date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
    }

    public static RankingWeek containing(OffsetDateTime time) {
        return containing(time.toInstant());
    }

    /** 주의 마지막 날(일요일). 화면에 "12/14 ~ 12/20"처럼 보일 끝 날짜다. */
    public LocalDate lastDay() {
        return start.plusDays(6);
    }

    /** 주 시작 시각(KST). point_history.occurred_at과 같은 KST 로컬 시각이다. */
    public LocalDateTime startAt() {
        return start.atStartOfDay();
    }

    /** 다음 주 시작 시각(KST). 이 시각은 이 주에 들지 않는다. */
    public LocalDateTime endExclusive() {
        return start.plusDays(7).atStartOfDay();
    }

    public RankingWeek previous() {
        return new RankingWeek(start.minusWeeks(1));
    }

    /**
     * 주 시작부터 지난 초(내림). 0부터 604799까지다. DB 집계의 {@code TIMESTAMPDIFF(SECOND, 주 시작, occurred_at)}과 같은
     * 값이다(둘 다 초 미만을 버린다).
     */
    public long secondsInto(OffsetDateTime time) {
        long seconds =
                Duration.between(start.atStartOfDay(KST).toInstant(), time.toInstant())
                        .getSeconds();
        if (seconds < 0 || seconds >= SECONDS_PER_WEEK) {
            throw new IllegalArgumentException("time is outside the week: " + time);
        }
        return seconds;
    }
}
