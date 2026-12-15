package com.ikae.snowthing.point.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ikae.snowthing.point.support.Bench;
import com.ikae.snowthing.point.support.BenchStores;

/**
 * ADR-4701 측정: 주간 포인트 랭킹을 어디서 계산할지 같은 데이터와 같은 동시성으로 비교한다 (IKA-232).
 *
 * <p>데이터: 회원 {@value #MEMBERS}명, 한 주 적립 내역 {@value #ROWS}행. 회원별 적립 수는 치우치게 나눈다(소수가 많이 쓴다). 5%는 하루
 * 상한에 걸린 0점 행이다. 측정 주는 운영 데이터와 겹치지 않는 먼 미래 주이고 회원 번호도 {@value #MEMBER_BASE}부터다.
 *
 * <p>비교 대상:
 *
 * <ol>
 *   <li>레디스 정렬 집합(채택). 실제 WeeklyRankingRedisStore를 쓴다.
 *   <li>읽을 때마다 MySQL GROUP BY. 실제 WeeklyRankingRepository를 쓴다(DB 대체 경로와 같은 SQL).
 *   <li>MySQL 주간 합계 표. 적립 트랜잭션에서 한 행을 더하고, 읽기는 인덱스 순서로 한다.
 *   <li>주기적 스냅숏. GROUP BY 결과를 프로세스 메모리에 정렬해 두고 읽는다. 재계산 사이에는 낡는다.
 * </ol>
 *
 * <p>모든 방식은 스레드 {@value #THREADS}개, MySQL 풀 {@value BenchStores#POOL_SIZE}개(운영 point-service와 같음)로
 * 돈다. 방식마다 한 번 데우고 {@value #ROUNDS}번 재서 처리량이 가운데인 회차를 쓴다. 정확성: 네 방식의 상위 20명과 표본 회원 {@value
 * #SAMPLE}명의 순위가 GROUP BY 결과와 같아야 한다.
 *
 * <p>실행: {@code flock /tmp/snowthing-bench.lock ./gradlew test -PincludeBenchmark --tests
 * '*WeeklyRankingAlternativesBenchmarkTest'}. 결과는 build/benchmark/weekly-ranking.md.
 */
@Tag("benchmark")
class WeeklyRankingAlternativesBenchmarkTest {

    static final int MEMBERS = 10_000;
    static final int ROWS = 200_000;
    static final long MEMBER_BASE = 900_000_000L;
    static final int THREADS = 32;
    static final int ROUNDS = 3;
    static final int SAMPLE = 200;
    static final int FAST_OPS = 20_000;
    static final int SLOW_OPS = 200;
    static final int TOP = 20;
    static final String PREFIX = "bench:ika232:ranking:";
    static final String SUMMARY = "bench_ika232_weekly_total";
    static final RankingWeek WEEK = new RankingWeek(LocalDate.of(2031, 3, 3));
    // 쓰기 비용 측정용. 측정 주를 건드리지 않게 다음 주에 쓴다.
    static final RankingWeek WRITE_WEEK = new RankingWeek(WEEK.start().plusWeeks(1));

    private static BenchStores stores;
    private static JdbcClient jdbc;
    private static JdbcTemplate template;
    private static WeeklyRankingRedisStore redisStore;
    private static WeeklyRankingRepository repository;
    private static List<MemberTotal> truthTop;
    private static Map<Long, Long> truthRank;
    private static long[] sample;

    @BeforeAll
    static void setUp() {
        stores = BenchStores.open();
        jdbc = stores.jdbc();
        template = new JdbcTemplate(stores.dataSource());
        redisStore = new WeeklyRankingRedisStore(stores.redis(), PREFIX, Duration.ofHours(2));
        repository = new WeeklyRankingRepository(jdbc);
        cleanUp();
        seed();
        template.execute(
                "CREATE TABLE "
                        + SUMMARY
                        + " (week_start DATE NOT NULL, member_id BIGINT NOT NULL, points BIGINT"
                        + " NOT NULL, reached_seconds INT NOT NULL, PRIMARY KEY (week_start,"
                        + " member_id), INDEX idx_rank (week_start, points DESC, reached_seconds,"
                        + " member_id)) ENGINE=InnoDB");
    }

    @AfterAll
    static void tearDown() {
        try {
            cleanUp();
        } finally {
            stores.close();
        }
    }

    private static void cleanUp() {
        template = template != null ? template : new JdbcTemplate(stores.dataSource());
        template.update(
                "DELETE FROM point_history WHERE member_id BETWEEN ? AND ?",
                MEMBER_BASE,
                MEMBER_BASE + MEMBERS + 1);
        template.execute("DROP TABLE IF EXISTS " + SUMMARY);
        RankingTestSupport.deleteKeys(stores.redis(), PREFIX);
    }

    /** 치우친 분포: r^2로 뽑아 앞 번호 회원이 더 많이 쓴다. */
    private static void seed() {
        Random random = new Random(232);
        List<Object[]> batch = new ArrayList<>(1_000);
        long weekSeconds = Duration.ofDays(7).toSeconds();
        for (int i = 0; i < ROWS; i++) {
            double r = random.nextDouble();
            long member = MEMBER_BASE + 1 + (long) (MEMBERS * r * r);
            LocalDateTime at =
                    WEEK.startAt()
                            .plusSeconds((long) (random.nextDouble() * weekSeconds))
                            .plusNanos(random.nextInt(1_000_000) * 1_000L);
            int amount = random.nextInt(100) < 5 ? 0 : 10;
            batch.add(
                    new Object[] {
                        UUID.randomUUID().toString(), member, amount, at.toLocalDate(), at
                    });
            if (batch.size() == 1_000) {
                insert(batch);
                batch.clear();
            }
        }
        // 모든 회원이 적어도 한 줄은 갖게 한다(회원 1만 명).
        for (long m = MEMBER_BASE + 1; m <= MEMBER_BASE + MEMBERS; m++) {
            LocalDateTime at = WEEK.startAt().plusHours(1);
            batch.add(new Object[] {UUID.randomUUID().toString(), m, 10, at.toLocalDate(), at});
            if (batch.size() == 1_000) {
                insert(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            insert(batch);
        }
        template.execute("ANALYZE TABLE point_history");
    }

    private static void insert(List<Object[]> rows) {
        template.batchUpdate(
                "INSERT INTO point_history (event_id, member_id, reason, amount, source_type,"
                        + " source_id, accrual_date, occurred_at, created_at) VALUES (?, ?,"
                        + " 'COMMENT_CREATED', ?, 'COMMENT', 1, ?, ?, NOW(6))",
                rows);
    }

    /** 한 방식. */
    interface Strategy {
        /** 측정 전에 한 번. 걸린 시간(초)을 돌려준다. 없으면 0. */
        double prepare();

        List<MemberTotal> top(int limit);

        long rank(long memberId);

        /** 적립 한 건이 이 방식에 더하는 일. 없으면 null. */
        default Runnable accrualCost(long memberId, int i) {
            return null;
        }

        String staleness();
    }

    @Test
    void compareWeeklyRankingStrategies() throws Exception {
        List<MemberTotal> all = new ArrayList<>(repository.totals(WEEK));
        all.sort(WeeklyRankingAlternativesBenchmarkTest::compare);
        assertThat(all).hasSize(MEMBERS);
        truthTop = all.subList(0, TOP);
        truthRank = competitionRanks(all);
        Random random = new Random(7);
        sample = new long[SAMPLE];
        for (int i = 0; i < SAMPLE; i++) {
            sample[i] = MEMBER_BASE + 1 + random.nextInt(MEMBERS);
        }
        long rowCount = jdbc.sql("SELECT COUNT(*) FROM point_history").query(Long.class).single();

        Map<String, Strategy> strategies = new LinkedHashMap<>();
        strategies.put("레디스 정렬 집합(채택)", new RedisSortedSet());
        strategies.put("읽을 때마다 MySQL GROUP BY", new MysqlGroupBy());
        strategies.put("MySQL 주간 합계 표", new MysqlSummaryTable());
        strategies.put("주기적 스냅숏(10분, 메모리)", new PeriodicSnapshot());

        StringBuilder md = new StringBuilder();
        md.append(
                String.format(
                        "회원 %,d명, 측정 주 적립 내역 %,d행(표 전체 %,d행), 스레드 %d개, MySQL 풀 %d개. 회차 %d번 중 처리량 가운데 값.%n%n",
                        MEMBERS, ROWS + MEMBERS, rowCount, THREADS, BenchStores.POOL_SIZE, ROUNDS));
        md.append(
                "| 방식 | 상위 20 처리량(건/초) | 상위 20 p50(ms) | 상위 20 p99(ms) | 내 순위 처리량(건/초) | 내 순위 p50(ms) | 내 순위 p99(ms) |"
                        + " 적립 1건 추가 비용 p50(ms) | 추가 비용 p99(ms) | 준비/재계산(초) | 낡음 | 정확성 |\n");
        md.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|\n");
        for (var entry : strategies.entrySet()) {
            Strategy s = entry.getValue();
            double prepare = s.prepare();
            boolean correct = s.top(TOP).equals(truthTop);
            for (long member : sample) {
                correct &= s.rank(member) == truthRank.get(member);
            }
            int readOps = s instanceof MysqlGroupBy ? SLOW_OPS : FAST_OPS;
            long phase = System.nanoTime();
            Bench.Run top = measure(readOps, i -> s.top(TOP));
            Bench.Run rank = measure(readOps, i -> s.rank(sample[i % SAMPLE]));
            Bench.Run write = null;
            if (s.accrualCost(MEMBER_BASE + 1, 0) != null) {
                write =
                        measure(
                                FAST_OPS,
                                i -> s.accrualCost(MEMBER_BASE + 1 + (i % MEMBERS), i).run());
            }
            md.append(
                    String.format(
                            "| %s | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s | %s |%n",
                            entry.getKey(),
                            Bench.fmt(top.throughput()),
                            Bench.fmt(top.p50()),
                            Bench.fmt(top.p99()),
                            Bench.fmt(rank.throughput()),
                            Bench.fmt(rank.p50()),
                            Bench.fmt(rank.p99()),
                            write == null ? "0 (없음)" : Bench.fmt(write.p50()),
                            write == null ? "0 (없음)" : Bench.fmt(write.p99()),
                            prepare == 0 ? "-" : Bench.fmt(prepare),
                            s.staleness(),
                            correct ? "일치" : "불일치"));
            System.out.printf(
                    "bench phase %s took %.1fs%n",
                    entry.getKey(), (System.nanoTime() - phase) / 1e9);
            assertThat(top.errors() + rank.errors()).as(entry.getKey()).isZero();
            assertThat(correct).as(entry.getKey()).isTrue();
        }
        md.append(
                "\n읽기 작업 수: GROUP BY는 회차마다 "
                        + SLOW_OPS
                        + "건, 나머지는 "
                        + FAST_OPS
                        + "건. 적립 추가 비용은 "
                        + FAST_OPS
                        + "건이고 측정 주 다음 주에 쓴다. 준비/재계산은 레디스는 DB 집계 + 임시 키 쓰기 + RENAME,"
                        + " 합계 표는 INSERT ... SELECT, 스냅숏은 DB 집계 + 정렬 시간이다.\n");
        Bench.report("weekly-ranking", md.toString());
    }

    private static Bench.Run measure(int ops, java.util.function.IntConsumer op) throws Exception {
        Bench.run(Math.min(ops, 200), THREADS, op);
        List<Bench.Run> runs = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            runs.add(Bench.run(ops, THREADS, op));
        }
        return Bench.median(runs);
    }

    static int compare(MemberTotal a, MemberTotal b) {
        return a.ranksBefore(b) ? -1 : b.ranksBefore(a) ? 1 : 0;
    }

    /** 1, 2, 2, 4 순위. 포인트와 닿은 시각이 모두 같으면 같은 순위다. */
    static Map<Long, Long> competitionRanks(List<MemberTotal> sorted) {
        Map<Long, Long> ranks = new HashMap<>();
        long rank = 0;
        MemberTotal previous = null;
        for (int i = 0; i < sorted.size(); i++) {
            MemberTotal current = sorted.get(i);
            if (previous == null || !current.tiesWith(previous)) {
                rank = i + 1;
            }
            ranks.put(current.memberId(), rank);
            previous = current;
        }
        return ranks;
    }

    static final class RedisSortedSet implements Strategy {
        @Override
        public double prepare() {
            long start = System.nanoTime();
            redisStore.replace(WEEK, repository.totals(WEEK));
            return (System.nanoTime() - start) / 1e9;
        }

        @Override
        public List<MemberTotal> top(int limit) {
            return redisStore.top(WEEK, limit);
        }

        @Override
        public long rank(long memberId) {
            return redisStore.total(WEEK, memberId).map(t -> redisStore.rankOf(WEEK, t)).orElse(0L);
        }

        @Override
        public Runnable accrualCost(long memberId, int i) {
            return () -> redisStore.add(WRITE_WEEK, memberId, 10, i % 604_800);
        }

        @Override
        public String staleness() {
            return "커밋 직후 반영. Redis 실패 시 다음 재구성(최대 10분)까지";
        }
    }

    static final class MysqlGroupBy implements Strategy {
        @Override
        public double prepare() {
            return 0;
        }

        @Override
        public List<MemberTotal> top(int limit) {
            return repository.top(WEEK, limit);
        }

        @Override
        public long rank(long memberId) {
            return repository.total(WEEK, memberId).map(t -> repository.rankOf(WEEK, t)).orElse(0L);
        }

        @Override
        public String staleness() {
            return "없음";
        }
    }

    static final class MysqlSummaryTable implements Strategy {
        @Override
        public double prepare() {
            long start = System.nanoTime();
            template.update("DELETE FROM " + SUMMARY);
            template.update(
                    "INSERT INTO "
                            + SUMMARY
                            + " (week_start, member_id, points, reached_seconds) SELECT ?, member_id,"
                            + " SUM(amount), TIMESTAMPDIFF(SECOND, ?, MAX(occurred_at)) FROM"
                            + " point_history WHERE occurred_at >= ? AND occurred_at < ? AND amount >"
                            + " 0 GROUP BY member_id",
                    WEEK.start(),
                    WEEK.startAt(),
                    WEEK.startAt(),
                    WEEK.endExclusive());
            return (System.nanoTime() - start) / 1e9;
        }

        @Override
        public List<MemberTotal> top(int limit) {
            return template.query(
                    "SELECT member_id, points, reached_seconds FROM "
                            + SUMMARY
                            + " WHERE week_start = ? ORDER BY points DESC, reached_seconds ASC,"
                            + " member_id ASC LIMIT ?",
                    (rs, n) ->
                            new MemberTotal(
                                    rs.getLong("member_id"),
                                    rs.getLong("points"),
                                    rs.getLong("reached_seconds")),
                    WEEK.start(),
                    limit);
        }

        @Override
        public long rank(long memberId) {
            List<long[]> mine =
                    template.query(
                            "SELECT points, reached_seconds FROM "
                                    + SUMMARY
                                    + " WHERE week_start = ? AND member_id = ?",
                            (rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)},
                            WEEK.start(),
                            memberId);
            if (mine.isEmpty()) {
                return 0;
            }
            Long ahead =
                    template.queryForObject(
                            "SELECT COUNT(*) FROM "
                                    + SUMMARY
                                    + " WHERE week_start = ? AND (points > ? OR (points = ? AND"
                                    + " reached_seconds < ?))",
                            Long.class,
                            WEEK.start(),
                            mine.get(0)[0],
                            mine.get(0)[0],
                            mine.get(0)[1]);
            return ahead + 1;
        }

        @Override
        public Runnable accrualCost(long memberId, int i) {
            return () ->
                    template.update(
                            "INSERT INTO "
                                    + SUMMARY
                                    + " (week_start, member_id, points, reached_seconds) VALUES (?, ?,"
                                    + " 10, ?) AS new ON DUPLICATE KEY UPDATE points = "
                                    + SUMMARY
                                    + ".points + new.points, reached_seconds = GREATEST("
                                    + SUMMARY
                                    + ".reached_seconds, new.reached_seconds)",
                            WRITE_WEEK.start(),
                            memberId,
                            i % 604_800);
        }

        @Override
        public String staleness() {
            return "없음(적립과 같은 트랜잭션)";
        }
    }

    static final class PeriodicSnapshot implements Strategy {
        private final AtomicReference<Snapshot> current = new AtomicReference<>();

        record Snapshot(List<MemberTotal> sorted, Map<Long, Long> ranks) {}

        @Override
        public double prepare() {
            long start = System.nanoTime();
            List<MemberTotal> all = new ArrayList<>(repository.totals(WEEK));
            all.sort(WeeklyRankingAlternativesBenchmarkTest::compare);
            current.set(new Snapshot(List.copyOf(all), competitionRanks(all)));
            return (System.nanoTime() - start) / 1e9;
        }

        @Override
        public List<MemberTotal> top(int limit) {
            List<MemberTotal> sorted = current.get().sorted();
            return sorted.subList(0, Math.min(limit, sorted.size()));
        }

        @Override
        public long rank(long memberId) {
            return current.get().ranks().getOrDefault(memberId, 0L);
        }

        @Override
        public String staleness() {
            return "최대 10분(재계산 주기). 서버마다 다를 수 있음";
        }
    }
}
