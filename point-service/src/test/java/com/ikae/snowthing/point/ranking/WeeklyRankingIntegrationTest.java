package com.ikae.snowthing.point.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.point.account.AccrualOutcome;
import com.ikae.snowthing.point.account.CommentAccrual;
import com.ikae.snowthing.point.account.LoginAccrual;
import com.ikae.snowthing.point.account.PointLedger;
import com.ikae.snowthing.point.ranking.WeeklyRanking.RankedMember;
import com.ikae.snowthing.point.ranking.WeeklyRanking.Source;

/**
 * 주간 랭킹을 실제 MySQL 시험 스키마와 레디스로 확인한다 (IKA-232, ADR-4701). 적립은 PointLedger를 그대로 거쳐 커밋 뒤 반영까지 본다.
 *
 * <p>시험 주는 2026-12-07(월)부터 12-13(일)이다. 레디스 키는 테스트 접두사만 쓰고 끝나면 지운다.
 */
@SpringBootTest(
        properties = {
            "snowthing.point.ranking.enabled=true",
            "snowthing.point.ranking.key-prefix=" + RankingTestSupport.PREFIX
        })
class WeeklyRankingIntegrationTest {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final RankingWeek WEEK = new RankingWeek(LocalDate.of(2026, 12, 7));
    private static final OffsetDateTime MONDAY = OffsetDateTime.of(2026, 12, 7, 9, 0, 0, 0, KST);

    @Autowired private PointLedger ledger;
    @Autowired private WeeklyRankingService ranking;
    @Autowired private WeeklyRankingRedisStore store;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate transactions;

    private long nextComment = 1;

    @BeforeEach
    void setUp() {
        clear();
    }

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql("DELETE FROM point_daily_accrual").update();
        jdbc.sql("DELETE FROM point_account").update();
        RankingTestSupport.deleteKeys(redis, RankingTestSupport.PREFIX);
    }

    private AccrualOutcome comment(long memberId, OffsetDateTime at) {
        return ledger.accrueComment(
                new CommentAccrual(UUID.randomUUID(), memberId, nextComment++, at));
    }

    private WeeklyRanking readRedis(int limit, Long memberId) {
        WeeklyRanking result = ranking.read(WEEK, limit, memberId);
        assertThat(result.source()).isEqualTo(Source.REDIS);
        return result;
    }

    @Test
    @DisplayName("커밋된 적립은 정렬 집합에 바로 더해진다. 댓글과 출석 모두 들어간다")
    void accrualUpdatesRedisAfterCommit() {
        ranking.rebuild(WEEK);
        comment(1, MONDAY);
        comment(1, MONDAY.plusMinutes(1));
        ledger.accrueDailyLogin(LoginAccrual.of(1, MONDAY.plusMinutes(2)));
        comment(2, MONDAY.plusMinutes(3));

        WeeklyRanking result = readRedis(10, 2L);

        assertThat(result.entries())
                .containsExactly(new RankedMember(1L, 1, 30), new RankedMember(2L, 2, 10));
        assertThat(result.member()).isEqualTo(new RankedMember(2L, 2, 10));
    }

    @Test
    @DisplayName("롤백된 적립은 랭킹에 들어가지 않는다")
    void rollbackDoesNotUpdate() {
        ranking.rebuild(WEEK);
        assertThatThrownBy(
                        () ->
                                transactions.executeWithoutResult(
                                        status -> {
                                            comment(7, MONDAY);
                                            throw new IllegalStateException("rollback");
                                        }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(store.total(WEEK, 7)).isEmpty();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM point_history").query(Long.class).single())
                .isZero();
    }

    @Test
    @DisplayName("상한에 걸린 적립(0점)과 중복은 랭킹을 바꾸지 않는다")
    void cappedAndDuplicateIgnored() {
        ranking.rebuild(WEEK);
        for (int i = 0; i < 11; i++) {
            comment(3, MONDAY.plusSeconds(i));
        }
        CommentAccrual again = new CommentAccrual(UUID.randomUUID(), 3, 999, MONDAY.plusHours(1));
        ledger.accrueComment(again);
        ledger.accrueComment(again);

        // 첫날 100점(11번째는 상한), 같은 날 한 시간 뒤 댓글도 상한이다.
        assertThat(store.total(WEEK, 3)).get().extracting(MemberTotal::points).isEqualTo(100L);
        // 닿은 시각은 마지막 양수 적립(10번째, 9초)이다.
        assertThat(store.total(WEEK, 3).get().reachedSeconds()).isEqualTo(9 * 3600 + 9);
    }

    @Test
    @DisplayName("포인트가 같으면 그 점수에 먼저 닿은 회원이 앞이다. 시각까지 같으면 같은 등수다")
    void tieBreak() {
        ranking.rebuild(WEEK);
        comment(10, MONDAY.plusMinutes(5));
        comment(11, MONDAY.plusMinutes(1));
        comment(12, MONDAY.plusMinutes(1));
        comment(13, MONDAY.plusMinutes(9));
        comment(13, MONDAY.plusMinutes(10));

        WeeklyRanking result = readRedis(10, 10L);

        assertThat(result.entries())
                .containsExactly(
                        new RankedMember(1L, 13, 20),
                        new RankedMember(2L, 11, 10),
                        new RankedMember(2L, 12, 10),
                        new RankedMember(4L, 10, 10));
        assertThat(result.member()).isEqualTo(new RankedMember(4L, 10, 10));
    }

    @Test
    @DisplayName("늦게 처리된 옛 사건은 닿은 시각을 앞당기지 않는다(DB의 MAX(occurred_at)과 같다)")
    void outOfOrderKeepsLatestReach() {
        ranking.rebuild(WEEK);
        comment(20, MONDAY.plusHours(5));
        comment(20, MONDAY.plusHours(1));

        MemberTotal inRedis = store.total(WEEK, 20).orElseThrow();
        assertThat(inRedis.points()).isEqualTo(20);
        assertThat(inRedis.reachedSeconds()).isEqualTo(14 * 3600);
        ranking.rebuild(WEEK);
        assertThat(store.total(WEEK, 20)).contains(inRedis);
    }

    @Test
    @DisplayName("적립은 처리 시각이 아니라 사건 시각의 주에 들어간다")
    void weekFromOccurredAt() {
        RankingWeek previous = WEEK.previous();
        ranking.rebuild(WEEK);
        comment(30, OffsetDateTime.of(2026, 12, 6, 23, 59, 59, 0, KST));
        comment(31, OffsetDateTime.of(2026, 12, 7, 0, 0, 0, 0, KST));

        assertThat(store.total(WEEK, 30)).isEmpty();
        assertThat(store.total(previous, 30)).isPresent();
        assertThat(store.total(WEEK, 31))
                .get()
                .extracting(MemberTotal::reachedSeconds)
                .isEqualTo(0L);
    }

    @Test
    @DisplayName("반영을 놓쳐 어긋난 정렬 집합은 재구성으로 DB와 같아진다")
    void rebuildHealsDrift() {
        ranking.rebuild(WEEK);
        comment(40, MONDAY);
        comment(41, MONDAY.plusMinutes(1));
        // 반영 누락(커밋 뒤 종료)과 잘못 더해진 값을 흉내 낸다.
        redis.opsForZSet().remove(store.key(WEEK), "40");
        redis.opsForZSet().add(store.key(WEEK), "41", RankingScore.encode(999, 0));

        ranking.rebuild(WEEK);

        assertThat(readRedis(10, null).entries())
                .containsExactly(new RankedMember(1L, 40, 10), new RankedMember(2L, 41, 10));
        assertThat(redis.getExpire(store.key(WEEK))).isPositive();
    }

    @Test
    @DisplayName("정기 재구성은 월요일 0시부터 한 시간 동안만 지난 주도 다시 만든다")
    void rebuildRecentWeeksCoversPreviousWeekOnlyRightAfterMonday() {
        RankingWeek next = new RankingWeek(WEEK.start().plusWeeks(1));
        // 일요일 23시 59분에 쓴 댓글. 지난 주의 마지막 재구성 뒤라 지난 주 키에 반영을 놓친 상황이다.
        RankingTestSupport.insertHistory(jdbc, 60, 10, WEEK.endExclusive().minusMinutes(1));
        RankingProperties enabled =
                new RankingProperties(
                        true, RankingTestSupport.PREFIX, null, null, 0, Duration.ofSeconds(30));

        service(enabled, next.startAt().plusMinutes(70)).rebuildRecentWeeks();
        assertThat(store.built(WEEK)).isFalse();
        assertThat(store.built(next)).isTrue();

        service(enabled, next.startAt().plusMinutes(5)).rebuildRecentWeeks();
        assertThat(store.built(WEEK)).isTrue();
        assertThat(readRedis(10, null).entries()).containsExactly(new RankedMember(1L, 60, 10));
    }

    private WeeklyRankingService service(RankingProperties properties, LocalDateTime kstNow) {
        return new WeeklyRankingService(
                properties,
                store,
                new WeeklyRankingRepository(jdbc),
                java.time.Clock.fixed(
                        kstNow.atZone(RankingWeek.KST).toInstant(), java.time.ZoneOffset.UTC));
    }

    @Test
    @DisplayName("같은 내역이면 레디스와 DB 대체 조회가 같은 순위와 점수를 돌려준다")
    void redisAndDatabaseAgree() {
        Random random = new Random(232);
        LocalDateTime start = WEEK.startAt();
        for (int i = 0; i < 600; i++) {
            long member = 100 + random.nextInt(80);
            int amount = random.nextInt(10) == 0 ? 0 : 10;
            // 같은 초에 겹치는 회원이 생기게 초 단위를 좁게 둔다.
            LocalDateTime at =
                    start.plusSeconds(random.nextInt(300) * 2000L)
                            .plusNanos(random.nextInt(999_999) * 1000L);
            RankingTestSupport.insertHistory(jdbc, member, amount, at);
        }
        // 주 밖의 행은 어느 쪽에도 들어가지 않는다.
        RankingTestSupport.insertHistory(jdbc, 100, 10, start.minusNanos(1000));
        RankingTestSupport.insertHistory(jdbc, 100, 10, WEEK.endExclusive());

        ranking.rebuild(WEEK);
        WeeklyRanking fromRedis = ranking.read(WEEK, 100, 150L);
        WeeklyRanking fromDb =
                new WeeklyRankingService(
                                new RankingProperties(false, null, null, null, 0, null),
                                store,
                                new WeeklyRankingRepository(jdbc),
                                java.time.Clock.systemUTC())
                        .read(WEEK, 100, 150L);

        assertThat(fromRedis.source()).isEqualTo(Source.REDIS);
        assertThat(fromDb.source()).isEqualTo(Source.DATABASE);
        assertThat(fromRedis.entries()).isEqualTo(fromDb.entries()).hasSizeGreaterThan(50);
        assertThat(fromRedis.member()).isEqualTo(fromDb.member());
        for (RankedMember entry : fromDb.entries().subList(0, 30)) {
            assertThat(ranking.read(WEEK, 1, entry.memberId()).member()).isEqualTo(entry);
        }
    }

    @Test
    @DisplayName("다시 만든 적 없는 주는 레디스가 아니라 DB로 답한다. 적립이 없는 회원은 순위 없이 0점이다")
    void unbuiltWeekFallsBackToDatabase() {
        comment(50, MONDAY);

        WeeklyRanking result = ranking.read(WEEK, 10, 51L);

        assertThat(result.source()).isEqualTo(Source.DATABASE);
        assertThat(result.entries()).containsExactly(new RankedMember(1L, 50, 10));
        assertThat(result.member()).isEqualTo(new RankedMember(null, 51, 0));
    }

    @Test
    @DisplayName("빈 주를 다시 만들면 키 없이 표시만 남고, 조회는 레디스에서 빈 목록이다")
    void emptyWeek() {
        ranking.rebuild(WEEK);

        WeeklyRanking result = readRedis(10, 60L);

        assertThat(result.entries()).isEmpty();
        assertThat(result.member()).isEqualTo(new RankedMember(null, 60, 0));
        assertThat(redis.hasKey(store.key(WEEK))).isFalse();
    }

    @Test
    @DisplayName("limit은 1~100으로 맞춘다")
    void limitClamped() {
        ranking.rebuild(WEEK);
        List<Long> members = new ArrayList<>();
        for (long member = 200; member < 330; member++) {
            members.add(member);
            RankingTestSupport.insertHistory(jdbc, member, 10, WEEK.startAt().plusSeconds(member));
        }
        ranking.rebuild(WEEK);

        assertThat(readRedis(500, null).entries()).hasSize(100);
        assertThat(readRedis(0, null).entries()).hasSize(1);
        assertThat(members).hasSize(130);
    }
}
