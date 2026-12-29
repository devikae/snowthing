package com.ikae.snowthing.domain.firstcome.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.ikae.snowthing.support.Bench;
import com.ikae.snowthing.support.BenchDb;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * ADR-4601 측정: 선착순 신청을 어떤 방식으로 정할지 같은 부하로 비교한다 (IKA-231).
 *
 * <p>부하: 회원 {@value #MEMBERS}명이 한 번씩, 그중 앞 {@value #REPEATERS}명은 한 번 더 신청한다(같은 회원 연타). 정원 {@value
 * #CAPACITY}. 동시 스레드 {@value #THREADS}개. MySQL 풀은 운영과 같은 20. 방식마다 한 번 데우고 {@value #ROUNDS}번 재서 처리량이
 * 가운데인 회차를 쓴다.
 *
 * <p>정확성: 당첨 수가 정원과 같고, 한 회원이 두 번 당첨되지 않고, 순번이 1부터 겹치지 않아야 한다.
 *
 * <p>실행: {@code ./gradlew test -PincludeBenchmark --tests '*FirstComeAlternativesBenchmarkTest'}.
 * 결과는 build/benchmark/first-come.md.
 */
@Tag("benchmark")
class FirstComeAlternativesBenchmarkTest {

    static final int MEMBERS = 3_000;
    static final int REPEATERS = 1_000;
    static final int CAPACITY = 100;
    static final int THREADS = 200;
    static final int ROUNDS = 3;
    static final long EVENT = 1L;
    static final String STREAM = "first-come:wins:bench";

    private static StandaloneRedis redis;
    private static BenchDb db;

    /** 신청 순서. 같은 회원의 두 번째 신청이 섞여 들어간다. */
    private static long[] requests;

    @BeforeAll
    static void setUp() {
        redis = StandaloneRedis.open();
        db = BenchDb.open();
        var jdbc = db.jdbc();
        jdbc.execute("DROP TABLE IF EXISTS bench_fc_winner");
        jdbc.execute("DROP TABLE IF EXISTS bench_fc_event");
        jdbc.execute(
                "CREATE TABLE bench_fc_event (id BIGINT PRIMARY KEY, capacity INT NOT NULL,"
                        + " taken INT NOT NULL, version BIGINT NOT NULL) ENGINE=InnoDB");
        jdbc.execute(
                "CREATE TABLE bench_fc_winner (id BIGINT AUTO_INCREMENT PRIMARY KEY, event_id"
                        + " BIGINT NOT NULL, member_id BIGINT NOT NULL, win_rank INT NOT NULL,"
                        + " UNIQUE KEY uk_member (event_id, member_id), UNIQUE KEY uk_rank"
                        + " (event_id, win_rank)) ENGINE=InnoDB");
        List<Long> order = new ArrayList<>();
        for (long m = 1; m <= MEMBERS; m++) {
            order.add(m);
        }
        for (long m = 1; m <= REPEATERS; m++) {
            order.add(m);
        }
        java.util.Collections.shuffle(order, new java.util.Random(42));
        requests = order.stream().mapToLong(Long::longValue).toArray();
    }

    @AfterAll
    static void tearDown() {
        try {
            db.jdbc().execute("DROP TABLE IF EXISTS bench_fc_winner");
            db.jdbc().execute("DROP TABLE IF EXISTS bench_fc_event");
            redis.template().delete(List.of(STREAM, FirstComeKeys.entrants(EVENT)));
        } finally {
            db.close();
            redis.close();
        }
    }

    /** 한 방식. 신청 한 건을 처리하고 결과는 저장소에 남긴다. */
    interface Strategy {
        void reset() throws Exception;

        void enter(long memberId) throws Exception;

        /** 당첨 (회원, 순번) 목록. */
        List<long[]> winners();

        default long retries() {
            return 0;
        }

        default void close() {}
    }

    @Test
    void compareFirstComeStrategies() throws Exception {
        Map<String, Strategy> strategies = new LinkedHashMap<>();
        strategies.put("레디스 Lua 스크립트(채택)", new RedisLua());
        strategies.put("레디스 INCR + SADD (스크립트 없이)", new RedisIncrNaive());
        strategies.put("MySQL 비관 락 (SELECT FOR UPDATE)", new MysqlPessimistic());
        strategies.put("MySQL 낙관 락 (version 재시도)", new MysqlOptimistic());
        strategies.put("MySQL 조건부 UPDATE (taken < capacity)", new MysqlConditionalUpdate());
        strategies.put("큐 직렬화 (작업자 1개가 차례로 MySQL 처리)", new QueueSerialized());

        StringBuilder md = new StringBuilder();
        md.append(
                "| 방식 | 처리량(건/초) | p50(ms) | p95(ms) | p99(ms) | 최대(ms) | 오류 | 당첨 수 | 중복 당첨 | 순번 겹침 | 재시도 |"
                        + " 같은 풀 다른 조회 p99(ms) | 연타: 당첨 수 | 연타: 중복 당첨 |\n");
        md.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        Map<String, int[]> correctness = new LinkedHashMap<>();
        Map<String, int[]> burstResults = new LinkedHashMap<>();
        for (var entry : strategies.entrySet()) {
            Strategy s = entry.getValue();
            List<Bench.Run> runs = new ArrayList<>();
            List<Double> probes = new ArrayList<>();
            int[] check = null;
            long retries = 0;
            for (int round = 0; round <= ROUNDS; round++) {
                s.reset();
                long retriesBefore = s.retries();
                Probe probe = Probe.start();
                Bench.Run run =
                        Bench.run(
                                requests.length,
                                THREADS,
                                i -> {
                                    try {
                                        s.enter(requests[i]);
                                    } catch (RuntimeException e) {
                                        throw e;
                                    } catch (Exception e) {
                                        throw new IllegalStateException(e);
                                    }
                                });
                double probeP99 = probe.stop();
                int[] c = check(s.winners());
                if (round > 0) {
                    runs.add(run);
                    probes.add(probeP99);
                    retries += s.retries() - retriesBefore;
                    if (check == null || c[1] + c[2] > check[1] + check[2] || c[0] != CAPACITY) {
                        check = c;
                    }
                }
            }
            Bench.Run r = Bench.median(runs);
            double probeP99 = probes.get(runs.indexOf(r));
            int[] burst = burst(s);
            s.close();
            correctness.put(entry.getKey(), check);
            burstResults.put(entry.getKey(), burst);
            md.append("| ")
                    .append(entry.getKey())
                    .append(" | ")
                    .append(Bench.fmt(r.throughput()))
                    .append(" | ")
                    .append(Bench.fmt(r.p50()))
                    .append(" | ")
                    .append(Bench.fmt(r.p95()))
                    .append(" | ")
                    .append(Bench.fmt(r.p99()))
                    .append(" | ")
                    .append(Bench.fmt(r.max()))
                    .append(" | ")
                    .append(r.errors())
                    .append(" | ")
                    .append(check[0])
                    .append(" | ")
                    .append(check[1])
                    .append(" | ")
                    .append(check[2])
                    .append(" | ")
                    .append(retries / ROUNDS)
                    .append(" | ")
                    .append(Bench.fmt(probeP99))
                    .append(" | ")
                    .append(burst[0])
                    .append(" | ")
                    .append(burst[1])
                    .append(" |\n");
        }
        md.append(
                String.format(
                        "%n신청 %d건(회원 %d명, 그중 %d명은 두 번), 정원 %d, 동시 스레드 %d, MySQL 풀 %d. 방식마다 한 번 데우고 %d번 재서"
                                + " 처리량이 가운데인 회차를 적었다. 정확성 칸은 %d회 중 가장 나쁜 회차, 재시도는 회차 평균이다.%n%n"
                                + "같은 풀 다른 조회: 신청이 도는 동안 같은 MySQL 풀로 10ms마다 SELECT 1을 보낸 지연. 사이트의 다른 화면이 받는"
                                + " 영향이다.%n%n"
                                + "연타: 회원 %d명이 %d번씩 동시에 누르는 별도 회차(정원 %d). 기대값은 당첨 %d, 중복 0이다. %d회 반복 중 가장"
                                + " 나쁜 결과.%n",
                        requests.length,
                        MEMBERS,
                        REPEATERS,
                        CAPACITY,
                        THREADS,
                        BenchDb.PROD_POOL_SIZE,
                        ROUNDS,
                        ROUNDS,
                        BURST_MEMBERS,
                        BURST_EACH,
                        CAPACITY,
                        BURST_MEMBERS,
                        BURST_TRIES));
        Bench.report("first-come", md.toString());

        assertThat(correctness.get("레디스 Lua 스크립트(채택)")).containsExactly(CAPACITY, 0, 0);
        assertThat(burstResults.get("레디스 Lua 스크립트(채택)")).containsExactly(BURST_MEMBERS, 0);
    }

    static final int BURST_MEMBERS = 60;
    static final int BURST_EACH = 20;
    static final int BURST_TRIES = 5;

    /** 같은 회원이 동시에 여러 번 누르는 경우. {당첨 수, 중복 당첨 회원 수} 중 가장 나쁜 회차. */
    private static int[] burst(Strategy s) throws Exception {
        int[] worst = null;
        for (int t = 0; t < BURST_TRIES; t++) {
            s.reset();
            Bench.run(
                    BURST_MEMBERS * BURST_EACH,
                    THREADS,
                    i -> {
                        try {
                            s.enter(1 + (i % BURST_MEMBERS));
                        } catch (RuntimeException e) {
                            throw e;
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    });
            int[] c = check(s.winners());
            int[] r = {c[0], c[1]};
            if (worst == null || r[1] > worst[1] || r[0] != BURST_MEMBERS) {
                worst = r;
            }
        }
        return worst;
    }

    /** 부하가 도는 동안 같은 풀로 가벼운 조회를 보내 지연을 잰다. */
    static final class Probe {
        private final Thread thread;
        private final List<Long> nanos = java.util.Collections.synchronizedList(new ArrayList<>());
        private volatile boolean running = true;

        private Probe() {
            thread =
                    Thread.ofPlatform()
                            .start(
                                    () -> {
                                        while (running) {
                                            long start = System.nanoTime();
                                            db.jdbc().queryForObject("SELECT 1", Integer.class);
                                            nanos.add(System.nanoTime() - start);
                                            try {
                                                Thread.sleep(10);
                                            } catch (InterruptedException e) {
                                                return;
                                            }
                                        }
                                    });
        }

        static Probe start() {
            return new Probe();
        }

        /** p99(ms). */
        double stop() throws InterruptedException {
            running = false;
            thread.join();
            long[] values = nanos.stream().mapToLong(Long::longValue).toArray();
            return Bench.summarize(values, 0, 1).p99();
        }
    }

    /** {당첨 수, 중복 당첨 회원 수, 겹친 순번 수}. */
    private static int[] check(List<long[]> winners) {
        java.util.Set<Long> members = new java.util.HashSet<>();
        java.util.Set<Long> ranks = new java.util.HashSet<>();
        int dupMembers = 0;
        int dupRanks = 0;
        for (long[] w : winners) {
            if (!members.add(w[0])) {
                dupMembers++;
            }
            if (!ranks.add(w[1])) {
                dupRanks++;
            }
        }
        return new int[] {winners.size(), dupMembers, dupRanks};
    }

    // ---- 레디스 ----

    static final class RedisLua implements Strategy {
        private final FirstComeRedisStore store = new FirstComeRedisStore(redis.template(), STREAM);
        private final long expire = System.currentTimeMillis() + 3_600_000;

        @Override
        public void reset() {
            redis.template().delete(List.of(STREAM, FirstComeKeys.entrants(EVENT)));
        }

        @Override
        public void enter(long memberId) {
            store.enter(EVENT, memberId, CAPACITY, expire);
        }

        @Override
        public List<long[]> winners() {
            // 스트림 항목이 당첨 기록이 된다. 해시가 아니라 스트림으로 세야 "당첨마다 기록 하나"까지 본다.
            List<long[]> out = new ArrayList<>();
            var records =
                    redis.template()
                            .opsForStream()
                            .range(STREAM, org.springframework.data.domain.Range.unbounded());
            for (var r : records) {
                out.add(
                        new long[] {
                            Long.parseLong((String) r.getValue().get("memberId")),
                            Long.parseLong((String) r.getValue().get("rank"))
                        });
            }
            return out;
        }
    }

    /** 흔한 첫 구현: 이미 당첨인지 본 뒤 INCR로 순번을 받고 SADD로 표시한다. 명령 사이가 원자적이지 않다. */
    static final class RedisIncrNaive implements Strategy {
        private static final String COUNTER = "first-come:bench:naive:count";
        private static final String MEMBERS = "first-come:bench:naive:members";
        private static final String WINNERS = "first-come:bench:naive:winners";
        private final StringRedisTemplate t = redis.template();

        @Override
        public void reset() {
            t.delete(List.of(COUNTER, MEMBERS, WINNERS));
        }

        @Override
        public void enter(long memberId) {
            String m = Long.toString(memberId);
            if (Boolean.TRUE.equals(t.opsForSet().isMember(MEMBERS, m))) {
                return;
            }
            long rank = t.opsForValue().increment(COUNTER);
            if (rank > CAPACITY) {
                t.opsForValue().decrement(COUNTER);
                return;
            }
            t.opsForSet().add(MEMBERS, m);
            t.opsForList().rightPush(WINNERS, m + ":" + rank);
        }

        @Override
        public List<long[]> winners() {
            List<long[]> out = new ArrayList<>();
            for (String v : t.opsForList().range(WINNERS, 0, -1)) {
                String[] p = v.split(":");
                out.add(new long[] {Long.parseLong(p[0]), Long.parseLong(p[1])});
            }
            return out;
        }

        @Override
        public void close() {
            reset();
        }
    }

    // ---- MySQL ----

    abstract static class Mysql implements Strategy {
        final AtomicLong retries = new AtomicLong();

        @Override
        public void reset() {
            db.jdbc().update("DELETE FROM bench_fc_winner");
            db.jdbc().update("DELETE FROM bench_fc_event");
            db.jdbc()
                    .update(
                            "INSERT INTO bench_fc_event (id, capacity, taken, version) VALUES (?, ?, 0, 0)",
                            EVENT,
                            CAPACITY);
        }

        @Override
        public List<long[]> winners() {
            return db.jdbc()
                    .query(
                            "SELECT member_id, win_rank FROM bench_fc_winner WHERE event_id = ?",
                            (rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)},
                            EVENT);
        }

        @Override
        public long retries() {
            return retries.get();
        }

        static boolean alreadyWon(Connection c, long memberId) throws SQLException {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "SELECT 1 FROM bench_fc_winner WHERE event_id = ? AND member_id = ?")) {
                ps.setLong(1, EVENT);
                ps.setLong(2, memberId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }

        static void insertWinner(Connection c, long memberId, long rank) throws SQLException {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "INSERT INTO bench_fc_winner (event_id, member_id, win_rank) VALUES (?, ?, ?)")) {
                ps.setLong(1, EVENT);
                ps.setLong(2, memberId);
                ps.setLong(3, rank);
                ps.executeUpdate();
            }
        }
    }

    /** 이벤트 행을 잠그고 남은 자리와 중복을 본 뒤 적는다. */
    static final class MysqlPessimistic extends Mysql {
        @Override
        public void enter(long memberId) throws SQLException {
            try (Connection c = db.dataSource().getConnection()) {
                c.setAutoCommit(false);
                try {
                    int taken;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "SELECT taken FROM bench_fc_event WHERE id = ? FOR UPDATE")) {
                        ps.setLong(1, EVENT);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            taken = rs.getInt(1);
                        }
                    }
                    if (taken < CAPACITY && !alreadyWon(c, memberId)) {
                        insertWinner(c, memberId, taken + 1);
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "UPDATE bench_fc_event SET taken = taken + 1 WHERE id = ?")) {
                            ps.setLong(1, EVENT);
                            ps.executeUpdate();
                        }
                    }
                    c.commit();
                } catch (SQLException e) {
                    c.rollback();
                    throw e;
                }
            }
        }
    }

    /** 잠그지 않고 읽은 version으로 올린다. 진 쪽은 다시 읽어 재시도한다(최대 100번). */
    static final class MysqlOptimistic extends Mysql {
        @Override
        public void enter(long memberId) throws SQLException {
            for (int attempt = 0; attempt < 100; attempt++) {
                try (Connection c = db.dataSource().getConnection()) {
                    c.setAutoCommit(false);
                    try {
                        int taken;
                        long version;
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "SELECT taken, version FROM bench_fc_event WHERE id = ?")) {
                            ps.setLong(1, EVENT);
                            try (ResultSet rs = ps.executeQuery()) {
                                rs.next();
                                taken = rs.getInt(1);
                                version = rs.getLong(2);
                            }
                        }
                        if (taken >= CAPACITY || alreadyWon(c, memberId)) {
                            c.commit();
                            return;
                        }
                        int updated;
                        try (PreparedStatement ps =
                                c.prepareStatement(
                                        "UPDATE bench_fc_event SET taken = taken + 1, version = version + 1"
                                                + " WHERE id = ? AND version = ?")) {
                            ps.setLong(1, EVENT);
                            ps.setLong(2, version);
                            updated = ps.executeUpdate();
                        }
                        if (updated == 0) {
                            c.rollback();
                            retries.incrementAndGet();
                            continue;
                        }
                        insertWinner(c, memberId, taken + 1);
                        c.commit();
                        return;
                    } catch (SQLIntegrityConstraintViolationException duplicate) {
                        c.rollback();
                        return;
                    } catch (SQLException e) {
                        c.rollback();
                        retries.incrementAndGet();
                    }
                }
            }
            throw new IllegalStateException("optimistic retries exhausted");
        }
    }

    /** 조건부 UPDATE 한 문장으로 자리를 잡고 LAST_INSERT_ID로 순번을 받는다. 같은 회원이 두 번 오면 유니크 위반으로 트랜잭션째 되돌린다. */
    static final class MysqlConditionalUpdate extends Mysql {
        @Override
        public void enter(long memberId) throws SQLException {
            try (Connection c = db.dataSource().getConnection()) {
                c.setAutoCommit(false);
                try {
                    int updated;
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE bench_fc_event SET taken = LAST_INSERT_ID(taken + 1)"
                                            + " WHERE id = ? AND taken < capacity")) {
                        ps.setLong(1, EVENT);
                        updated = ps.executeUpdate();
                    }
                    if (updated == 0) {
                        c.commit();
                        return;
                    }
                    long rank;
                    try (PreparedStatement ps = c.prepareStatement("SELECT LAST_INSERT_ID()");
                            ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        rank = rs.getLong(1);
                    }
                    insertWinner(c, memberId, rank);
                    c.commit();
                } catch (SQLIntegrityConstraintViolationException duplicate) {
                    c.rollback();
                } catch (SQLException e) {
                    c.rollback();
                    throw e;
                }
            }
        }
    }

    /**
     * SQS 같은 큐에 넣고 작업자 하나가 차례로 처리하는 방식을 흉내 낸다. 요청 스레드는 결과가 나올 때까지 기다린다(사용자는 당첨 여부를 바로 알아야 하므로).
     * 네트워크 큐 왕복은 빠져 있어 실제 SQS보다 유리한 조건이다.
     */
    static final class QueueSerialized extends Mysql {
        private final LinkedBlockingQueue<Object[]> queue = new LinkedBlockingQueue<>();
        private final Thread worker;

        QueueSerialized() {
            worker =
                    Thread.ofPlatform()
                            .daemon()
                            .start(
                                    () -> {
                                        while (!Thread.currentThread().isInterrupted()) {
                                            try {
                                                Object[] job = queue.take();
                                                handle(job);
                                            } catch (InterruptedException e) {
                                                return;
                                            }
                                        }
                                    });
        }

        @SuppressWarnings("unchecked")
        private void handle(Object[] job) {
            long memberId = (Long) job[0];
            CompletableFuture<Void> done = (CompletableFuture<Void>) job[1];
            try {
                // 작업자가 다시 떠도 이어 가야 하므로 상태는 메모리가 아니라 DB에서 읽는다. 작업자가 하나라 잠금은 필요 없다.
                Integer taken =
                        db.jdbc()
                                .queryForObject(
                                        "SELECT COUNT(*) FROM bench_fc_winner WHERE event_id = ?",
                                        Integer.class,
                                        EVENT);
                boolean won =
                        !db.jdbc()
                                .queryForList(
                                        "SELECT 1 FROM bench_fc_winner WHERE event_id = ? AND member_id = ?",
                                        EVENT,
                                        memberId)
                                .isEmpty();
                if (taken < CAPACITY && !won) {
                    db.jdbc()
                            .update(
                                    "INSERT INTO bench_fc_winner (event_id, member_id, win_rank) VALUES (?, ?, ?)",
                                    EVENT,
                                    memberId,
                                    taken + 1);
                }
                done.complete(null);
            } catch (RuntimeException e) {
                done.completeExceptionally(e);
            }
        }

        @Override
        public void enter(long memberId) throws Exception {
            CompletableFuture<Void> done = new CompletableFuture<>();
            queue.put(new Object[] {memberId, done});
            done.get(60, TimeUnit.SECONDS);
        }

        @Override
        public void close() {
            worker.interrupt();
        }
    }
}
