package com.ikae.snowthing.domain.point.attendance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.ikae.snowthing.domain.point.repository.PointOutboxRepository;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;
import com.ikae.snowthing.support.Bench;
import com.ikae.snowthing.support.BenchDb;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * ADR-4702 측정: 하루 첫 로그인 적재에서 중복을 어디서 거를지 같은 부하로 비교한다 (IKA-232).
 *
 * <p>부하: 회원 {@value #MEMBERS}명이 하루에 {@value #REQUESTS_PER_MEMBER}번씩 요청한다(합계 5만 건). 요청은 서버 {@value
 * #SERVERS}대에 무작위로 나뉜다. 서버는 판단 상태(캐시, 작업 스레드)를 따로 갖는 객체 두 개로 흉내 낸다. 요청 스레드는 {@value #THREADS}개다.
 * MySQL 풀은 운영과 같은 20. 각 방식은 실제 PointOutboxWriter(point_outbox INSERT ... ON DUPLICATE KEY)로 쓴다.
 *
 * <ol>
 *   <li>요청마다 outbox INSERT. 요청 스레드에서 바로 쓴다. 중복은 유일 키가 거른다.
 *   <li>프로세스 안 캐시로 먼저 거르고 outbox(채택). 실제 DailyLoginPointRecorder를 쓴다.
 *   <li>레디스 SET NX로 먼저 거르고 outbox. 요청 스레드에서 SET NX를 부르고, 이긴 요청만 작업 스레드에 넘긴다.
 * </ol>
 *
 * <p>잰 것: 요청 스레드가 이 기능 때문에 더 쓴 시간(p50, p99), outbox INSERT 시도 수, 만들어진 행 수, SQS 메시지 수(릴레이는 행마다 한 번
 * 보낸다), 레디스 호출 수, 작업 스레드가 다 쓸 때까지 걸린 시간. 정확성: 행이 회원마다 정확히 하나여야 한다.
 *
 * <p>실행: {@code flock /tmp/snowthing-bench.lock ./gradlew test -PincludeBenchmark --tests
 * '*DailyLoginPointAlternativesBenchmarkTest'}. 결과는 build/benchmark/daily-login-points.md. 다른 테스트가
 * point_outbox를 지우지 않게 SNOWTHING_TEST_DB_URL을 point_outbox만 있는 별도 스키마로 두고 돌리는 편이 낫다.
 */
@Tag("benchmark")
class DailyLoginPointAlternativesBenchmarkTest {

    static final int MEMBERS = 1_000;
    static final int REQUESTS_PER_MEMBER = 50;
    static final int SERVERS = 2;
    static final int THREADS = 32;
    static final int ROUNDS = 3;
    static final long MEMBER_BASE = 800_000_000L;
    static final String REDIS_PREFIX = "bench:ika232:attendance:";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static BenchDb db;
    private static StandaloneRedis redis;
    private static long[] requestMembers;
    private static int[] requestServers;

    @BeforeAll
    static void setUp() {
        db = BenchDb.open();
        redis = StandaloneRedis.open();
        List<Long> order = new ArrayList<>();
        for (int r = 0; r < REQUESTS_PER_MEMBER; r++) {
            for (long m = 1; m <= MEMBERS; m++) {
                order.add(MEMBER_BASE + m);
            }
        }
        java.util.Collections.shuffle(order, new Random(232));
        requestMembers = order.stream().mapToLong(Long::longValue).toArray();
        Random random = new Random(42);
        requestServers = new int[requestMembers.length];
        for (int i = 0; i < requestServers.length; i++) {
            requestServers[i] = random.nextInt(SERVERS);
        }
        cleanUp();
    }

    @AfterAll
    static void tearDown() {
        try {
            cleanUp();
        } finally {
            redis.close();
            db.close();
        }
    }

    private static void cleanUp() {
        db.jdbc()
                .update(
                        "DELETE FROM point_outbox WHERE member_id BETWEEN ? AND ?",
                        MEMBER_BASE,
                        MEMBER_BASE + MEMBERS + 1);
        StringRedisTemplate template = redis.template();
        var keys = template.keys(REDIS_PREFIX + "*");
        if (keys != null && !keys.isEmpty()) {
            template.delete(keys);
        }
    }

    /** INSERT 시도를 센다. 쓰기 자체는 실제 writer가 한다. */
    static final class CountingWriter extends PointOutboxWriter {
        final AtomicLong inserts = new AtomicLong();

        CountingWriter() {
            super(new PointOutboxRepository(db.jdbc()), Clock.systemUTC(), true);
        }

        @Override
        public void dailyLogin(long memberId, LocalDateTime occurredAt) {
            inserts.incrementAndGet();
            super.dailyLogin(memberId, occurredAt);
        }
    }

    /** 서버 한 대의 판단 상태. */
    interface Server {
        void onRequest(long memberId);

        /** 작업 스레드가 남은 쓰기를 끝낼 때까지 기다린다. */
        void drain() throws InterruptedException;

        default long redisCalls() {
            return 0;
        }
    }

    interface Strategy {
        Server newServer(CountingWriter writer);
    }

    @Test
    void compareDailyLoginStrategies() throws Exception {
        Map<String, Strategy> strategies = new LinkedHashMap<>();
        strategies.put("요청마다 outbox INSERT", EveryRequest::new);
        strategies.put("프로세스 안 캐시 후 outbox(채택)", InProcess::new);
        strategies.put("레디스 SET NX 후 outbox", RedisSetNx::new);

        StringBuilder md = new StringBuilder();
        md.append(
                String.format(
                        "회원 %,d명 x 하루 %d번 = 요청 %,d건, 서버 %d대(요청은 무작위로 나뉨), 요청 스레드 %d개, MySQL 풀 %d개. 회차 %d번 중 처리량 가운데 값.%n%n",
                        MEMBERS,
                        REQUESTS_PER_MEMBER,
                        requestMembers.length,
                        SERVERS,
                        THREADS,
                        BenchDb.PROD_POOL_SIZE,
                        ROUNDS));
        md.append(
                "| 방식 | 요청 처리량(건/초) | 추가 지연 p50(ms) | p95(ms) | p99(ms) | 최대(ms) | outbox INSERT 시도 | outbox 행 |"
                        + " SQS 메시지 | 레디스 호출 | 쓰기 마무리(초) | 요청 오류(4회 합) | 회원당 행 1개 |\n");
        md.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|\n");
        for (var entry : strategies.entrySet()) {
            List<Bench.Run> runs = new ArrayList<>();
            List<long[]> counts = new ArrayList<>();
            int errorsAllRounds = 0;
            for (int round = 0; round <= ROUNDS; round++) {
                cleanUp();
                CountingWriter writer = new CountingWriter();
                List<Server> servers = new ArrayList<>();
                for (int s = 0; s < SERVERS; s++) {
                    servers.add(entry.getValue().newServer(writer));
                }
                Bench.Run run =
                        Bench.run(
                                requestMembers.length,
                                THREADS,
                                i -> servers.get(requestServers[i]).onRequest(requestMembers[i]));
                long drainStart = System.nanoTime();
                for (Server server : servers) {
                    server.drain();
                }
                long drainMillis = (System.nanoTime() - drainStart) / 1_000_000;
                long rows = rows();
                long distinct = distinctMembers();
                long redisCalls = servers.stream().mapToLong(Server::redisCalls).sum();
                errorsAllRounds += run.errors();
                // 요청마다 INSERT하는 방식은 같은 키를 동시에 쓰다 교착(deadlock)으로 실패하는 요청이 생긴다. 실패도 결과로 센다.
                assertThat(rows).as(entry.getKey()).isEqualTo(MEMBERS).isEqualTo(distinct);
                if (round > 0) {
                    runs.add(run);
                    counts.add(new long[] {writer.inserts.get(), rows, redisCalls, drainMillis});
                }
            }
            Bench.Run median = Bench.median(runs);
            long[] c = counts.get(runs.indexOf(median));
            md.append(
                    String.format(
                            "| %s | %s | %s | %s | %s | %s | %,d | %,d | %,d | %,d | %s | %,d | 예 |%n",
                            entry.getKey(),
                            Bench.fmt(median.throughput()),
                            Bench.fmt(median.p50()),
                            Bench.fmt(median.p95()),
                            Bench.fmt(median.p99()),
                            Bench.fmt(median.max()),
                            c[0],
                            c[1],
                            c[1],
                            c[2],
                            Bench.fmt(c[3] / 1000.0),
                            errorsAllRounds));
        }
        md.append(
                "\n추가 지연은 요청 스레드가 이 기능에서 쓴 시간이다(컨트롤러 시간은 빼고 잼). SQS 메시지 수는 릴레이가 outbox 행마다 한 번 보내므로 행 수와 같다."
                        + " INSERT 시도가 행 수보다 많은 만큼은 유일 키에서 아무것도 하지 않고 끝난 문장이다."
                        + " 요청 오류는 데우기를 포함한 4회 동안 요청 스레드로 올라온 예외(교착 등) 수의 합이다. 채택안은 쓰기가 실패해도 요청으로 올리지 않고 다음 요청에서 다시 쓴다.\n");
        Bench.report("daily-login-points", md.toString());
    }

    private static long rows() {
        return db.jdbc()
                .queryForObject(
                        "SELECT COUNT(*) FROM point_outbox WHERE member_id BETWEEN ? AND ?",
                        Long.class,
                        MEMBER_BASE,
                        MEMBER_BASE + MEMBERS);
    }

    private static long distinctMembers() {
        return db.jdbc()
                .queryForObject(
                        "SELECT COUNT(DISTINCT member_id) FROM point_outbox WHERE member_id BETWEEN ? AND ?",
                        Long.class,
                        MEMBER_BASE,
                        MEMBER_BASE + MEMBERS);
    }

    /** 1. 요청마다 요청 스레드에서 바로 INSERT. */
    static final class EveryRequest implements Server {
        private final CountingWriter writer;

        EveryRequest(CountingWriter writer) {
            this.writer = writer;
        }

        @Override
        public void onRequest(long memberId) {
            writer.dailyLogin(memberId, LocalDateTime.now(KST));
        }

        @Override
        public void drain() {}
    }

    /** 2. 채택안. 실제 DailyLoginPointRecorder. */
    static final class InProcess implements Server {
        private final DailyLoginPointRecorder recorder;

        InProcess(CountingWriter writer) {
            recorder = new DailyLoginPointRecorder(writer, Clock.systemUTC(), true);
        }

        @Override
        public void onRequest(long memberId) {
            recorder.onAuthenticatedRequest(memberId);
        }

        @Override
        public void drain() throws InterruptedException {
            recorder.shutdown();
        }
    }

    /** 3. 레디스 SET NX로 서버 사이에서도 한 번만 넘기고, 쓰기는 채택안과 같은 작업 스레드 하나가 한다. */
    static final class RedisSetNx implements Server {
        private final CountingWriter writer;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final AtomicLong calls = new AtomicLong();

        RedisSetNx(CountingWriter writer) {
            this.writer = writer;
        }

        @Override
        public void onRequest(long memberId) {
            LocalDateTime now = LocalDateTime.now(KST);
            LocalDate today = now.toLocalDate();
            calls.incrementAndGet();
            Boolean first =
                    redis.template()
                            .opsForValue()
                            .setIfAbsent(
                                    REDIS_PREFIX + memberId + ":" + today,
                                    "1",
                                    Duration.ofHours(26));
            if (Boolean.TRUE.equals(first)) {
                executor.execute(() -> writer.dailyLogin(memberId, now));
            }
        }

        @Override
        public void drain() throws InterruptedException {
            executor.shutdown();
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }

        @Override
        public long redisCalls() {
            return calls.get();
        }
    }
}
