package com.ikae.snowthing.point.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.point.ranking.WeeklyRanking.RankedMember;

/** 주 계산, 점수 인코딩, 등수 매기기 (IKA-232). 스프링과 DB 없이 본다. */
class RankingScoreTest {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);

    @Test
    @DisplayName("주는 월요일 0시(KST)에 바뀐다. 일요일 23:59:59는 지난주, UTC로 적힌 시각도 KST로 본다")
    void weekBoundary() {
        assertThat(RankingWeek.containing(OffsetDateTime.of(2026, 12, 20, 23, 59, 59, 0, KST)))
                .isEqualTo(new RankingWeek(LocalDate.of(2026, 12, 14)));
        assertThat(RankingWeek.containing(OffsetDateTime.of(2026, 12, 21, 0, 0, 0, 0, KST)))
                .isEqualTo(new RankingWeek(LocalDate.of(2026, 12, 21)));
        // 2026-12-20T15:00Z = 12-21 00:00 KST
        assertThat(RankingWeek.containing(Instant.parse("2026-12-20T15:00:00Z")).start())
                .isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(new RankingWeek(LocalDate.of(2026, 12, 14)).lastDay())
                .isEqualTo(LocalDate.of(2026, 12, 20));
        assertThatThrownBy(() -> new RankingWeek(LocalDate.of(2026, 12, 15)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("주 안의 초는 0부터 604799까지이고 초 미만은 버린다")
    void secondsInto() {
        RankingWeek week = new RankingWeek(LocalDate.of(2026, 12, 14));
        assertThat(week.secondsInto(OffsetDateTime.of(2026, 12, 14, 0, 0, 0, 999_999_999, KST)))
                .isZero();
        assertThat(week.secondsInto(OffsetDateTime.of(2026, 12, 20, 23, 59, 59, 0, KST)))
                .isEqualTo(604_799);
        assertThatThrownBy(() -> week.secondsInto(OffsetDateTime.of(2026, 12, 21, 0, 0, 0, 0, KST)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("점수가 크면 포인트가 크거나, 포인트가 같고 먼저 닿았다. 인코딩은 되돌릴 수 있다")
    void scoreOrdering() {
        double early = RankingScore.encode(120, 10);
        double late = RankingScore.encode(120, 500_000);
        double more = RankingScore.encode(121, 604_799);

        assertThat(more).isGreaterThan(early);
        assertThat(early).isGreaterThan(late);
        assertThat(RankingScore.points(late)).isEqualTo(120);
        assertThat(RankingScore.reachedSeconds(late)).isEqualTo(500_000);
        assertThat(RankingScore.points(RankingScore.encode(0, 0))).isZero();
    }

    @Test
    @DisplayName("상한 근처(포인트 9×10^9 바로 아래)에서도 double이 정수를 정확히 담는다")
    void precisionAtLimit() {
        long points = RankingScore.MAX_POINTS - 1;
        double score = RankingScore.encode(points, 604_799);
        assertThat(RankingScore.points(score)).isEqualTo(points);
        assertThat(RankingScore.reachedSeconds(score)).isEqualTo(604_799);
        assertThat(RankingScore.encode(points, 604_798) - score).isEqualTo(1.0);
        assertThatThrownBy(() -> RankingScore.encode(RankingScore.MAX_POINTS, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("포인트와 닿은 시각이 모두 같으면 같은 등수이고 다음 등수는 건너뛴다")
    void competitionRanks() {
        List<RankedMember> ranked =
                WeeklyRankingService.rank(
                        List.of(
                                new MemberTotal(5, 100, 10),
                                new MemberTotal(3, 90, 20),
                                new MemberTotal(4, 90, 20),
                                new MemberTotal(1, 90, 21),
                                new MemberTotal(2, 10, 0)));

        assertThat(ranked).extracting(RankedMember::rank).containsExactly(1L, 2L, 2L, 4L, 5L);
        assertThat(ranked).extracting(RankedMember::memberId).containsExactly(5L, 3L, 4L, 1L, 2L);
    }

    @Test
    @DisplayName("레디스가 실패하면 문이 닫혔다가 정해진 시간 뒤 다시 열린다. 경고는 1분에 한 번이다")
    void gate() {
        long[] now = {0};
        RedisGate gate = new RedisGate(java.time.Duration.ofSeconds(30), () -> now[0]);
        assertThat(gate.open()).isTrue();
        assertThat(gate.trip()).isTrue();
        assertThat(gate.open()).isFalse();
        now[0] = java.time.Duration.ofSeconds(29).toNanos();
        assertThat(gate.open()).isFalse();
        assertThat(gate.trip()).isFalse();
        now[0] = java.time.Duration.ofSeconds(60).toNanos();
        assertThat(gate.open()).isTrue();
        assertThat(gate.trip()).isTrue();
    }
}
