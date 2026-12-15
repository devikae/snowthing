package com.ikae.snowthing.point.ranking;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.ikae.snowthing.point.account.PointAccruedEvent;
import com.ikae.snowthing.point.ranking.WeeklyRanking.RankedMember;
import com.ikae.snowthing.point.ranking.WeeklyRanking.Source;

/**
 * 주간 포인트 랭킹 (IKA-232, 설계 047_point_ranking/01_design.md, ADR-4701).
 *
 * <ul>
 *   <li>적립 반영({@link #recordAccrual}): 적립 커밋 뒤 정렬 집합에 더한다. 실패해도 예외를 올리지 않는다. 적립은 이미 커밋됐고, 놓친 몫은
 *       재구성이 고친다.
 *   <li>재구성({@link #rebuild}): point_history에서 한 주를 다시 집계해 정렬 집합을 바꿔 끼운다.
 *   <li>조회({@link #read}): 플래그가 켜져 있고 레디스가 열려 있고 그 주를 만든 적이 있으면 레디스로, 아니면 DB 집계로 답한다. 어느 쪽이 답했는지
 *       source에 적는다.
 * </ul>
 *
 * <p>플래그가 꺼져 있으면 레디스를 한 번도 부르지 않는다.
 */
public class WeeklyRankingService {

    static final Duration PREVIOUS_WEEK_WINDOW = Duration.ofHours(1);

    private static final Logger log = LoggerFactory.getLogger(WeeklyRankingService.class);

    private final RankingProperties properties;
    private final WeeklyRankingRedisStore store;
    private final WeeklyRankingRepository repository;
    private final RedisGate gate;
    private final Clock clock;

    public WeeklyRankingService(
            RankingProperties properties,
            WeeklyRankingRedisStore store,
            WeeklyRankingRepository repository,
            Clock clock) {
        this(properties, store, repository, new RedisGate(properties.redisBackoff()), clock);
    }

    WeeklyRankingService(
            RankingProperties properties,
            WeeklyRankingRedisStore store,
            WeeklyRankingRepository repository,
            RedisGate gate,
            Clock clock) {
        this.properties = properties;
        this.store = store;
        this.repository = repository;
        this.gate = gate;
        this.clock = clock;
    }

    public RankingWeek currentWeek() {
        return RankingWeek.containing(clock.instant());
    }

    public int clampLimit(int limit) {
        return Math.max(1, Math.min(limit, properties.maxLimit()));
    }

    public void recordAccrual(PointAccruedEvent event) {
        if (!properties.enabled() || event.amount() <= 0 || !gate.open()) {
            return;
        }
        RankingWeek week = RankingWeek.containing(event.occurredAt());
        try {
            store.add(week, event.memberId(), event.amount(), week.secondsInto(event.occurredAt()));
        } catch (RuntimeException failure) {
            if (gate.trip()) {
                log.warn(
                        "point ranking update skipped, will heal at next rebuild: memberId={},"
                                + " week={}, error={}",
                        event.memberId(),
                        week.start(),
                        failure.getClass().getSimpleName());
            }
        }
    }

    /**
     * 정기 재구성. 이번 주를 다시 만들고, 주가 바뀐 뒤 첫 한 시간 안이면 지난 주도 한 번 더 만든다. 지난 주의 마지막 재구성은 일요일 23시 50분쯤이라, 그 뒤에
     * 반영을 놓친 적립(레디스 순간 장애, 늦게 처리된 메시지)은 이렇게 하지 않으면 지난 주 키에 끝까지 빠진다.
     */
    public void rebuildRecentWeeks() {
        RankingWeek current = currentWeek();
        rebuild(current);
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), RankingWeek.KST);
        if (now.isBefore(current.startAt().plus(PREVIOUS_WEEK_WINDOW))) {
            rebuild(current.previous());
        }
    }

    /** 한 주를 DB에서 다시 만든다. 레디스 문이 닫혀 있어도 시도한다(성공하면 레디스가 돌아왔다는 뜻이고 놓친 몫이 고쳐진다). */
    public boolean rebuild(RankingWeek week) {
        if (!properties.enabled()) {
            return false;
        }
        long started = System.nanoTime();
        try {
            List<MemberTotal> totals = repository.totals(week);
            store.replace(week, totals);
            log.info(
                    "point ranking rebuilt: week={}, members={}, elapsedMs={}",
                    week.start(),
                    totals.size(),
                    (System.nanoTime() - started) / 1_000_000);
            return true;
        } catch (RuntimeException failure) {
            gate.trip();
            log.warn(
                    "point ranking rebuild failed: week={}, error={}",
                    week.start(),
                    failure.getClass().getSimpleName());
            return false;
        }
    }

    public WeeklyRanking read(RankingWeek week, int limit, Long memberId) {
        int clamped = clampLimit(limit);
        if (properties.enabled() && gate.open()) {
            try {
                if (store.built(week)) {
                    List<MemberTotal> top = store.top(week, clamped);
                    RankedMember member = null;
                    if (memberId != null) {
                        Optional<MemberTotal> total = store.total(week, memberId);
                        member =
                                total.map(
                                                found ->
                                                        new RankedMember(
                                                                store.rankOf(week, found),
                                                                memberId,
                                                                found.points()))
                                        .orElse(new RankedMember(null, memberId, 0));
                    }
                    return new WeeklyRanking(week, Source.REDIS, rank(top), member);
                }
            } catch (RuntimeException failure) {
                if (gate.trip()) {
                    log.warn(
                            "point ranking read fell back to database: week={}, error={}",
                            week.start(),
                            failure.getClass().getSimpleName());
                }
            }
        }
        List<MemberTotal> top = repository.top(week, clamped);
        RankedMember member = null;
        if (memberId != null) {
            member =
                    repository
                            .total(week, memberId)
                            .map(
                                    found ->
                                            new RankedMember(
                                                    repository.rankOf(week, found),
                                                    memberId,
                                                    found.points()))
                            .orElse(new RankedMember(null, memberId, 0));
        }
        return new WeeklyRanking(week, Source.DATABASE, rank(top), member);
    }

    /** 정렬된 목록에 등수를 붙인다. 포인트와 닿은 시각이 모두 같으면 같은 등수이고 다음 등수는 건너뛴다(1, 2, 2, 4). */
    static List<RankedMember> rank(List<MemberTotal> sorted) {
        List<RankedMember> ranked = new ArrayList<>(sorted.size());
        long rank = 0;
        MemberTotal previous = null;
        for (int i = 0; i < sorted.size(); i++) {
            MemberTotal total = sorted.get(i);
            if (previous == null || !previous.tiesWith(total)) {
                rank = i + 1L;
            }
            ranked.add(new RankedMember(rank, total.memberId(), total.points()));
            previous = total;
        }
        return ranked;
    }
}
