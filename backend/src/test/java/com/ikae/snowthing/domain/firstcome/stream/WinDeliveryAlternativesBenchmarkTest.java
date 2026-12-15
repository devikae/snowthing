package com.ikae.snowthing.domain.firstcome.stream;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import com.ikae.snowthing.domain.firstcome.config.FirstComeProperties;
import com.ikae.snowthing.support.Bench;
import com.ikae.snowthing.support.BenchDb;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * ADR-4602 측정: 레디스가 정한 당첨을 MySQL 기록으로 옮기는 방법을 같은 부하로 비교한다 (IKA-231).
 *
 * <p>평소 회차: 당첨 {@value #WINS}건을 스레드 {@value #PRODUCERS}개가 한꺼번에 낸다. 요청 쪽이 넘기는 데 걸린 시간(신청 응답에 더해지는
 * 시간), 낸 순간부터 MySQL에 행이 생길 때까지(끝에서 끝), 모두 적힐 때까지 걸린 시간을 잰다. 폴링하는 방식은 운영과 같은 1초 간격이다.
 *
 * <p>장애 회차: 받는 쪽을 끈 채 {@value #OUTAGE_WINS}건을 내고, 받는 쪽 하나는 일부를 읽다가 ACK 없이 죽는다. 다시 켠 뒤 15초 안에 몇 건이
 * 적혔는지 센다.
 *
 * <p>실행: {@code ./gradlew test -PincludeBenchmark --tests '*WinDeliveryAlternativesBenchmarkTest'}.
 * 결과는 build/benchmark/win-delivery.md.
 */
@Tag("benchmark")
class WinDeliveryAlternativesBenchmarkTest {

    static final int WINS = 2_000;
    static final int OUTAGE_WINS = 500;
    static final int PRODUCERS = 50;
    static final long POLL_MS = 1_000;
    static final Duration CLAIM_IDLE = Duration.ofSeconds(2);
    static final String STREAM = "first-come:wins:delivery-bench";
    static final String DEAD = STREAM + ":dead";
    static final String GROUP = "bench-recorder";
    static final String CHANNEL = "first-come:wins:pubsub-bench";

    private static StandaloneRedis redis;
    private static BenchDb db;

    @BeforeAll
    static void setUp() {
        redis = StandaloneRedis.open();
        db = BenchDb.open();
        db.jdbc().execute("DROP TABLE IF EXISTS bench_win");
        db.jdbc().execute("DROP TABLE IF EXISTS bench_win_outbox");
        db.jdbc()
                .execute(
                        "CREATE TABLE bench_win (id BIGINT AUTO_INCREMENT PRIMARY KEY, member_id BIGINT NOT NULL,"
                                + " win_rank INT NOT NULL, UNIQUE KEY uk_member (member_id)) ENGINE=InnoDB");
        db.jdbc()
                .execute(
                        "CREATE TABLE bench_win_outbox (id BIGINT AUTO_INCREMENT PRIMARY KEY, member_id BIGINT"
                                + " NOT NULL, win_rank INT NOT NULL, done TINYINT NOT NULL DEFAULT 0, KEY"
                                + " idx_due (done, id)) ENGINE=InnoDB");
    }

    @AfterAll
    static void tearDown() {
        try {
            db.jdbc().execute("DROP TABLE IF EXISTS bench_win");
            db.jdbc().execute("DROP TABLE IF EXISTS bench_win_outbox");
            redis.template().delete(List.of(STREAM, DEAD));
        } finally {
            db.close();
            redis.close();
        }
    }

    /** 낸 시각(나노초)과 적힌 뒤 끝에서 끝 지연. 회원 번호가 키다. */
    static final Map<Long, Long> producedAt = new ConcurrentHashMap<>();

    static final Map<Long, Long> endToEnd = new ConcurrentHashMap<>();
    static final AtomicInteger duplicates = new AtomicInteger();

    /** 받는 쪽이 한 건을 적는다. 같은 회원이 다시 오면 한 행만 남는다. */
    static void record(long memberId, int rank) {
        int inserted =
                db.jdbc()
                        .update(
                                "INSERT IGNORE INTO bench_win (member_id, win_rank) VALUES (?, ?)",
                                memberId,
                                rank);
        if (inserted == 0) {
            duplicates.incrementAndGet();
            return;
        }
        Long start = producedAt.get(memberId);
        if (start != null) {
            endToEnd.put(memberId, System.nanoTime() - start);
        }
    }

    static int rows() {
        return db.jdbc().queryForObject("SELECT COUNT(*) FROM bench_win", Integer.class);
    }

    interface Delivery {
        void reset();

        /** 요청 쪽에서 당첨 한 건을 넘긴다. */
        void produce(long memberId, int rank);

        void startConsumer();

        void stopConsumer();

        /** 받는 쪽이 일부를 읽다가 ACK 없이 죽는 장면. 받는 쪽이 없는 방식은 아무것도 하지 않는다. */
        default void crashMidway() {}

        default boolean hasConsumer() {
            return true;
        }
    }

    @Test
    void compareWinDelivery() throws Exception {
        Map<String, Delivery> deliveries = new LinkedHashMap<>();
        deliveries.put("레디스 스트림 + 소비자 그룹(채택)", new StreamDelivery());
        deliveries.put("요청 안에서 MySQL에 바로 쓰기", new DirectInsert());
        deliveries.put("레디스 Pub/Sub", new PubSubDelivery());
        deliveries.put("MySQL 아웃박스 + 폴링", new OutboxDelivery());

        StringBuilder md = new StringBuilder();
        md.append(
                "| 방식 | 요청 쪽 p50(ms) | 요청 쪽 p99(ms) | 요청 실패 | 요청 쪽이 쓰는 저장소 | 끝에서 끝 p50(ms) | 끝에서 끝 p99(ms) | 모두 적힐 때까지(s) |"
                        + " 적힌 행 | 장애: 잃은 건수 |\n");
        md.append("|---|---:|---:|---:|---|---:|---:|---:|---:|---:|\n");
        Map<String, Integer> lost = new LinkedHashMap<>();
        for (var entry : deliveries.entrySet()) {
            Delivery d = entry.getValue();
            // 데우기
            normalRun(d, 200);
            Object[] r = normalRun(d, WINS);
            int lostCount = outageRun(d);
            lost.put(entry.getKey(), lostCount);
            d.stopConsumer();
            Bench.Run produce = (Bench.Run) r[0];
            Bench.Run e2e = (Bench.Run) r[1];
            md.append("| ")
                    .append(entry.getKey())
                    .append(" | ")
                    .append(Bench.fmt(produce.p50()))
                    .append(" | ")
                    .append(Bench.fmt(produce.p99()))
                    .append(" | ")
                    .append(produce.errors())
                    .append(" | ")
                    .append(
                            d instanceof StreamDelivery || d instanceof PubSubDelivery
                                    ? "레디스"
                                    : "MySQL")
                    .append(" | ")
                    .append(Bench.fmt(e2e.p50()))
                    .append(" | ")
                    .append(Bench.fmt(e2e.p99()))
                    .append(" | ")
                    .append(Bench.fmt((Double) r[2]))
                    .append(" | ")
                    .append(r[3])
                    .append(" | ")
                    .append(d.hasConsumer() ? Integer.toString(lostCount) : "해당 없음")
                    .append(" |\n");
        }
        md.append(
                String.format(
                        "%n당첨 %d건, 내는 스레드 %d개, MySQL 풀 %d, 폴링 간격 %dms(운영과 같음), 소비자 batch 50. 끝에서 끝은 요청 쪽이 넘긴"
                                + " 순간부터 MySQL에 행이 생긴 순간까지다. 요청 실패는 넘기다 예외가 난 건수다(재시도 없음).%n%n"
                                + "장애: 받는 쪽을 끈 채 %d건을 내고, 레디스 스트림과 아웃박스는 받는 쪽 하나가 50건을 읽거나 잠근 채 ACK나 커밋 없이"
                                + " 죽는다. 다시 켜고 15초 안에 적히지 않은 건수다. 스트림의 재처리 대기는 측정 시간을 줄이려 %ds로 뒀다(운영 30초).%n",
                        WINS,
                        PRODUCERS,
                        BenchDb.PROD_POOL_SIZE,
                        POLL_MS,
                        OUTAGE_WINS,
                        CLAIM_IDLE.toSeconds()));
        Bench.report("win-delivery", md.toString());

        assertThat(lost.get("레디스 스트림 + 소비자 그룹(채택)")).isZero();
    }

    /** {요청 쪽 지연, 끝에서 끝 지연, 모두 적힐 때까지 초, 적힌 행}. */
    private static Object[] normalRun(Delivery d, int wins) throws Exception {
        d.stopConsumer();
        d.reset();
        db.jdbc().update("DELETE FROM bench_win");
        producedAt.clear();
        endToEnd.clear();
        duplicates.set(0);
        d.startConsumer();
        long started = System.nanoTime();
        Bench.Run produce =
                Bench.run(
                        wins,
                        PRODUCERS,
                        i -> {
                            long member = i + 1L;
                            producedAt.put(member, System.nanoTime());
                            d.produce(member, i + 1);
                        });
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (endToEnd.size() + produce.errors() < wins && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        double drained = (System.nanoTime() - started) / 1e9;
        long[] e2e = endToEnd.values().stream().mapToLong(Long::longValue).toArray();
        return new Object[] {produce, Bench.summarize(e2e, 0, drained), drained, rows()};
    }

    /** 잃은 건수. */
    private static int outageRun(Delivery d) throws Exception {
        if (!d.hasConsumer()) {
            return 0;
        }
        d.stopConsumer();
        d.reset();
        db.jdbc().update("DELETE FROM bench_win");
        producedAt.clear();
        endToEnd.clear();
        for (int i = 0; i < OUTAGE_WINS; i++) {
            d.produce(i + 1L, i + 1);
        }
        d.crashMidway();
        d.startConsumer();
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (rows() < OUTAGE_WINS && System.nanoTime() < deadline) {
            Thread.sleep(100);
        }
        return OUTAGE_WINS - rows();
    }

    /** 일정 간격으로 한 작업을 부르는 스레드. 스프링 스케줄러(fixedDelay) 흉내. */
    static final class Ticker {
        private final Thread thread;
        private volatile boolean running = true;

        Ticker(Runnable tick) {
            thread =
                    Thread.ofPlatform()
                            .daemon()
                            .start(
                                    () -> {
                                        while (running) {
                                            try {
                                                tick.run();
                                            } catch (RuntimeException e) {
                                                System.err.println("tick failed: " + e);
                                            }
                                            try {
                                                Thread.sleep(POLL_MS);
                                            } catch (InterruptedException e) {
                                                return;
                                            }
                                        }
                                    });
        }

        void stop() {
            running = false;
            thread.interrupt();
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    static final class StreamDelivery implements Delivery {
        private final FirstComeWinConsumer consumer =
                new FirstComeWinConsumer(
                        redis.template(),
                        win -> {
                            record(win.memberId(), win.rank());
                            return FirstComeWinWriter.Result.RECORDED;
                        },
                        new FirstComeProperties(true, CLAIM_IDLE, 5, 50),
                        STREAM,
                        DEAD,
                        GROUP,
                        "bench-a",
                        FirstComeWinConsumer.DEFAULT_DEAD_AFTER);
        private Ticker ticker;

        @Override
        public void reset() {
            redis.template().delete(List.of(STREAM, DEAD));
            consumer.ensureGroup();
        }

        @Override
        public void produce(long memberId, int rank) {
            redis.template()
                    .opsForStream()
                    .add(
                            STREAM,
                            Map.of(
                                    "eventId", "1",
                                    "memberId", Long.toString(memberId),
                                    "rank", Integer.toString(rank),
                                    "wonAt", Long.toString(System.currentTimeMillis())));
        }

        @Override
        public void startConsumer() {
            ticker = new Ticker(consumer::scheduledPoll);
        }

        @Override
        public void stopConsumer() {
            if (ticker != null) {
                ticker.stop();
                ticker = null;
            }
        }

        @Override
        public void crashMidway() {
            // 다른 서버가 50건을 받아 가고 ACK 전에 죽는다.
            redis.template()
                    .opsForStream()
                    .read(
                            Consumer.from(GROUP, "bench-crashed"),
                            StreamReadOptions.empty().count(50),
                            StreamOffset.create(STREAM, ReadOffset.lastConsumed()));
        }
    }

    static final class DirectInsert implements Delivery {
        @Override
        public void reset() {}

        @Override
        public void produce(long memberId, int rank) {
            record(memberId, rank);
        }

        @Override
        public void startConsumer() {}

        @Override
        public void stopConsumer() {}

        @Override
        public boolean hasConsumer() {
            return false;
        }
    }

    static final class PubSubDelivery implements Delivery {
        private RedisMessageListenerContainer container;

        @Override
        public void reset() {}

        @Override
        public void produce(long memberId, int rank) {
            redis.template().convertAndSend(CHANNEL, memberId + ":" + rank);
        }

        @Override
        public void startConsumer() {
            container = new RedisMessageListenerContainer();
            container.setConnectionFactory(redis.template().getConnectionFactory());
            container.addMessageListener(
                    (message, pattern) -> {
                        String[] parts = new String(message.getBody()).split(":");
                        record(Long.parseLong(parts[0]), Integer.parseInt(parts[1]));
                    },
                    new ChannelTopic(CHANNEL));
            container.afterPropertiesSet();
            container.start();
            // 구독이 실제로 붙을 때까지 잠깐 기다린다.
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void stopConsumer() {
            if (container != null) {
                try {
                    container.stop();
                    container.destroy();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                container = null;
            }
        }
    }

    static final class OutboxDelivery implements Delivery {
        private Ticker ticker;

        @Override
        public void reset() {
            db.jdbc().update("DELETE FROM bench_win_outbox");
        }

        @Override
        public void produce(long memberId, int rank) {
            db.jdbc()
                    .update(
                            "INSERT INTO bench_win_outbox (member_id, win_rank) VALUES (?, ?)",
                            memberId,
                            rank);
        }

        private int relayOnce() {
            try (Connection c = db.dataSource().getConnection()) {
                c.setAutoCommit(false);
                List<long[]> batch = new ArrayList<>();
                try (PreparedStatement ps =
                        c.prepareStatement(
                                "SELECT id, member_id, win_rank FROM bench_win_outbox WHERE done = 0 ORDER BY id"
                                        + " LIMIT 50 FOR UPDATE SKIP LOCKED")) {
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            batch.add(new long[] {rs.getLong(1), rs.getLong(2), rs.getLong(3)});
                        }
                    }
                }
                for (long[] row : batch) {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT IGNORE INTO bench_win (member_id, win_rank) VALUES (?, ?)")) {
                        ps.setLong(1, row[1]);
                        ps.setLong(2, row[2]);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "UPDATE bench_win_outbox SET done = 1 WHERE id = ?")) {
                        ps.setLong(1, row[0]);
                        ps.executeUpdate();
                    }
                }
                c.commit();
                long now = System.nanoTime();
                for (long[] row : batch) {
                    Long start = producedAt.get(row[1]);
                    if (start != null) {
                        endToEnd.put(row[1], now - start);
                    }
                }
                return batch.size();
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void startConsumer() {
            ticker =
                    new Ticker(
                            () -> {
                                int rounds = 0;
                                while (relayOnce() >= 50
                                        && ++rounds < FirstComeWinConsumer.MAX_ROUNDS_PER_TICK) {
                                    // 꽉 찬 묶음이면 더 읽는다(스트림 소비자와 같은 규칙)
                                }
                            });
        }

        @Override
        public void stopConsumer() {
            if (ticker != null) {
                ticker.stop();
                ticker = null;
            }
        }

        @Override
        public void crashMidway() {
            // 릴레이 하나가 50건을 잠그고 커밋 없이 죽는다. 연결이 끊기면 MySQL이 되돌린다.
            try (Connection c = db.dataSource().getConnection()) {
                c.setAutoCommit(false);
                try (PreparedStatement ps =
                        c.prepareStatement(
                                "SELECT id FROM bench_win_outbox WHERE done = 0 ORDER BY id LIMIT 50 FOR UPDATE")) {
                    ps.executeQuery().close();
                }
                c.rollback();
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
