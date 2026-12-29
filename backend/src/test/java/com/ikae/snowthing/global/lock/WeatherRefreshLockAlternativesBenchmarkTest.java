package com.ikae.snowthing.global.lock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.resortweather.cache.GlobalWeatherSnapshotStore;
import com.ikae.snowthing.domain.resortweather.cache.LocalWeatherRefreshCoordinator;
import com.ikae.snowthing.domain.resortweather.cache.WeatherSnapshotStore;
import com.ikae.snowthing.domain.resortweather.service.ResortWeatherService;
import com.ikae.snowthing.domain.resortweather.source.ResortWeatherSource;
import com.ikae.snowthing.domain.resortweather.source.ResortWeatherSourceRegistry;
import com.ikae.snowthing.domain.resortweather.source.WeatherReading;
import com.ikae.snowthing.domain.resortweather.source.WeatherSourceType;
import com.ikae.snowthing.global.cache.RedisCacheStore;
import com.ikae.snowthing.global.cache.TieredGlobalCache;
import com.ikae.snowthing.global.lock.DistributedLock.Attempt;
import com.ikae.snowthing.global.lock.DistributedLock.Outcome;
import com.ikae.snowthing.support.Bench;
import com.ikae.snowthing.support.BenchDb;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * ADR-4604 측정: 서버 두 대가 같은 리조트 기온을 동시에 처음 읽을 때, 서버 사이 잠금을 어떻게 걸지 비교한다 (IKA-231).
 *
 * <p>운영 코드 그대로({@link ResortWeatherService}, {@link LocalWeatherRefreshCoordinator}, 레디스 스냅샷 저장소)에
 * 잠금만 바꿔 끼운다. 서버마다 서비스, 서버 안 조정, 잠금 객체를 따로 만들고 저장소(레디스)만 같이 쓴다. 외부 날씨 API는 한 번에 {@value
 * #ORIGIN_MS}ms 걸리는 가짜다.
 *
 * <p>잰 것: 빈 키에 요청이 몰릴 때 원본 호출 수와 요청 지연, 잠금 한 번 잡고 푸는 비용, 잠금을 잡은 서버가 죽거나 멈췄을 때 다른 서버가 다시 받을 수 있기까지의
 * 시간, 레디스가 죽었을 때의 원본 호출과 오류.
 *
 * <p>실행: {@code ./gradlew test -PincludeBenchmark --tests
 * '*WeatherRefreshLockAlternativesBenchmarkTest'}. 결과는 build/benchmark/weather-lock.md.
 */
@Tag("benchmark")
class WeatherRefreshLockAlternativesBenchmarkTest {

    static final int REQUESTS = 64;
    static final int THREADS = 64;
    static final long ORIGIN_MS = 300;
    static final int ROUNDS = 5;
    static final int LOCK_PAIRS = 2_000;
    static final Duration STALL_CAP = Duration.ofSeconds(15);

    enum Way {
        NONE("서버 간 잠금 없음(지금, 서버 안에서만 합침)"),
        MYSQL("MySQL GET_LOCK / RELEASE_LOCK"),
        REDIS("레디스 SET NX PX + Lua 풀기(채택)");

        final String label;

        Way(String label) {
            this.label = label;
        }
    }

    private static StandaloneRedis redis;
    private static BenchDb db;
    private static final List<String> usedKeys = new ArrayList<>();

    @BeforeAll
    static void setUp() {
        redis = StandaloneRedis.open();
        db = BenchDb.open();
    }

    @AfterAll
    static void tearDown() {
        try {
            for (String key : usedKeys) {
                redis.template().delete("cache:" + key);
                redis.template().delete(RedisDistributedLock.redisKey(key));
            }
        } finally {
            redis.close();
            db.close();
        }
    }

    /** 한 회차의 결과. */
    record Cold(Bench.Run run, int originCalls, int empty) {}

    @Test
    void compareCrossServerLocks() throws Exception {
        ExecutorService refreshPool = Executors.newFixedThreadPool(2);
        try {
            Map<Way, List<Cold>> normal = new EnumMap<>(Way.class);
            Map<Way, List<Cold>> outage = new EnumMap<>(Way.class);
            Map<Way, Bench.Run> pairs = new EnumMap<>(Way.class);
            for (Way way : Way.values()) {
                normal.put(way, rounds(way, redis, refreshPool));
                try (StandaloneRedis down = StandaloneRedis.unreachable()) {
                    outage.put(way, rounds(way, down, refreshPool));
                }
                pairs.put(way, lockPairs(way));
            }
            String deathRedis = Bench.fmt(redisTakeoverSeconds()) + "초";
            String stallRedis = Bench.fmt(redisTakeoverSeconds()) + "초";
            String deathMysql = Bench.fmt(mysqlTakeoverSeconds(true) * 1000) + "ms";
            double stall = mysqlTakeoverSeconds(false);
            String stallMysql =
                    stall < 0 ? STALL_CAP.toSeconds() + "초 넘게 풀리지 않음" : Bench.fmt(stall) + "초";

            String md =
                    normalTable(normal, pairs)
                            + "\n"
                            + holderTable(deathRedis, stallRedis, deathMysql, stallMysql)
                            + "\n"
                            + outageTable(outage)
                            + notes();
            Bench.report("weather-lock", md);

            assertThat(normal.get(Way.REDIS)).allSatisfy(c -> assertThat(c.originCalls()).isOne());
            assertThat(outage.get(Way.REDIS))
                    .allSatisfy(c -> assertThat(c.run().errors()).isZero());
        } finally {
            refreshPool.shutdownNow();
        }
    }

    /** 빈 키에 요청 64개를 서버 두 대가 반씩 받는다. 회차마다 새 리조트 코드와 새 서버 두 대. */
    private static List<Cold> rounds(Way way, StandaloneRedis storeConnection, ExecutorService pool)
            throws Exception {
        List<Cold> results = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            String code =
                    "BL" + way.ordinal() + round + UUID.randomUUID().toString().substring(0, 8);
            usedKeys.add(WeatherSnapshotStore.key(code));
            AtomicInteger originCalls = new AtomicInteger();
            AtomicInteger empty = new AtomicInteger();
            ResortWeatherService a = server(way, code, storeConnection, originCalls, pool);
            ResortWeatherService b = server(way, code, storeConnection, originCalls, pool);
            Bench.Run run =
                    Bench.run(
                            REQUESTS,
                            THREADS,
                            i -> {
                                ResortWeatherService server = (i & 1) == 0 ? a : b;
                                if (server.getWeather(code).isEmpty()) {
                                    empty.incrementAndGet();
                                }
                            });
            results.add(new Cold(run, originCalls.get(), empty.get()));
        }
        return results;
    }

    private static ResortWeatherService server(
            Way way,
            String code,
            StandaloneRedis storeConnection,
            AtomicInteger originCalls,
            ExecutorService pool) {
        ResortRepository resorts = mock(ResortRepository.class);
        Resort resort = mock(Resort.class);
        when(resort.getCode()).thenReturn(code);
        when(resorts.findServiceResorts()).thenReturn(List.of(resort));
        ResortWeatherSourceRegistry registry = mock(ResortWeatherSourceRegistry.class);
        when(registry.sourcesFor(anyString())).thenReturn(List.of(new SlowSource(originCalls)));
        WeatherSnapshotStore store =
                new GlobalWeatherSnapshotStore(
                        new TieredGlobalCache(
                                new RedisCacheStore(storeConnection.template()), "redis"));
        return new ResortWeatherService(
                resorts,
                registry,
                store,
                new LocalWeatherRefreshCoordinator(pool, lock(way, storeConnection)));
    }

    private static DistributedLock lock(Way way, StandaloneRedis connection) {
        return switch (way) {
            case NONE -> DistributedLock.NONE;
            case MYSQL -> new MySqlGetLock(db.dataSource());
            case REDIS -> new RedisDistributedLock(connection.template());
        };
    }

    /** 잠금만 잡고 바로 푸는 것을 한 스레드에서 차례로 반복한다. */
    private static Bench.Run lockPairs(Way way) throws Exception {
        DistributedLock lock = lock(way, redis);
        String name = "bench-pair-" + UUID.randomUUID();
        usedKeys.add(name);
        return Bench.run(
                LOCK_PAIRS,
                1,
                i -> {
                    try (Attempt attempt = lock.tryAcquire(name, Duration.ofSeconds(10))) {
                        if (attempt.outcome() != Outcome.ACQUIRED) {
                            throw new IllegalStateException(attempt.outcome().name());
                        }
                    }
                });
    }

    /** 잡은 서버가 풀지 않고 사라진다(죽음이든 멈춤이든 레디스에서는 같다). 다른 서버가 잡기까지의 초. */
    private static double redisTakeoverSeconds() throws InterruptedException {
        String name = "bench-holder-" + UUID.randomUUID();
        usedKeys.add(name);
        RedisDistributedLock holder = new RedisDistributedLock(redis.template());
        RedisDistributedLock other = new RedisDistributedLock(redis.template());
        assertThat(holder.tryAcquire(name, LocalWeatherRefreshCoordinator.LOCK_TTL).outcome())
                .isEqualTo(Outcome.ACQUIRED);
        long started = System.nanoTime();
        while (true) {
            try (Attempt attempt =
                    other.tryAcquire(name, LocalWeatherRefreshCoordinator.LOCK_TTL)) {
                if (attempt.outcome() == Outcome.ACQUIRED) {
                    return (System.nanoTime() - started) / 1e9;
                }
            }
            Thread.sleep(10);
        }
    }

    /**
     * MySQL에서 잡은 서버가 사라진다. dies면 연결을 끊고(프로세스 종료), 아니면 연결을 둔 채 풀지 않는다(스레드 멈춤, 긴 GC). 다른 서버가 잡기까지의 초.
     * {@link #STALL_CAP} 안에 못 잡으면 -1.
     */
    private static double mysqlTakeoverSeconds(boolean dies) throws Exception {
        String name = "bench-holder-" + UUID.randomUUID();
        MySqlGetLock other = new MySqlGetLock(db.dataSource());
        Connection holder =
                DriverManager.getConnection(
                        System.getenv("SNOWTHING_TEST_DB_URL"),
                        System.getenv("SNOWTHING_TEST_DB_USERNAME"),
                        System.getenv("SNOWTHING_TEST_DB_PASSWORD"));
        try {
            assertThat(MySqlGetLock.getLock(holder, MySqlGetLock.lockName(name))).isEqualTo(1);
            if (dies) {
                holder.abort(Runnable::run);
            }
            long started = System.nanoTime();
            long deadline = started + STALL_CAP.toNanos();
            while (System.nanoTime() < deadline) {
                try (Attempt attempt = other.tryAcquire(name, Duration.ZERO)) {
                    if (attempt.outcome() == Outcome.ACQUIRED) {
                        return (System.nanoTime() - started) / 1e9;
                    }
                }
                Thread.sleep(10);
            }
            return -1;
        } finally {
            if (!holder.isClosed()) {
                holder.close();
            }
        }
    }

    private static String normalTable(Map<Way, List<Cold>> results, Map<Way, Bench.Run> pairs) {
        StringBuilder md = new StringBuilder();
        md.append("### 빈 키에 동시 요청 64개 (레디스 정상)\n\n");
        md.append(
                "| 방식 | 원본 호출(회차별, 이상적 1) | 요청 p50(ms) | 요청 p99(ms) | 최대(ms) | 빈 응답 | 오류 | 잠금 잡고 풀기 p50(ms) | 잠금 잡고 풀기"
                        + " p99(ms) |\n");
        md.append("|---|---|---:|---:|---:|---:|---:|---:|---:|\n");
        for (Way way : Way.values()) {
            List<Cold> rounds = results.get(way);
            Bench.Run median = Bench.median(rounds.stream().map(Cold::run).toList());
            Bench.Run pair = pairs.get(way);
            md.append("| ")
                    .append(way.label)
                    .append(" | ")
                    .append(origins(rounds))
                    .append(" | ")
                    .append(Bench.fmt(median.p50()))
                    .append(" | ")
                    .append(Bench.fmt(median.p99()))
                    .append(" | ")
                    .append(Bench.fmt(median.max()))
                    .append(" | ")
                    .append(rounds.stream().mapToInt(Cold::empty).sum())
                    .append(" | ")
                    .append(rounds.stream().mapToInt(c -> c.run().errors()).sum())
                    .append(" | ")
                    .append(way == Way.NONE ? "해당 없음" : Bench.fmt(pair.p50()))
                    .append(" | ")
                    .append(way == Way.NONE ? "해당 없음" : Bench.fmt(pair.p99()))
                    .append(" |\n");
        }
        return md.toString();
    }

    private static String holderTable(
            String deathRedis, String stallRedis, String deathMysql, String stallMysql) {
        return "### 잠금을 잡은 서버가 풀지 못하고 사라질 때, 다른 서버가 잡기까지\n\n"
                + "| 방식 | 잡은 서버가 죽음(연결 끊김) | 잡은 서버가 멈춤(연결은 살아 있음) |\n"
                + "|---|---:|---:|\n"
                + "| "
                + Way.NONE.label
                + " | 해당 없음(기다리지 않음) | 해당 없음(기다리지 않음) |\n"
                + "| "
                + Way.MYSQL.label
                + " | "
                + deathMysql
                + " | "
                + stallMysql
                + " |\n"
                + "| "
                + Way.REDIS.label
                + " | "
                + deathRedis
                + " | "
                + stallRedis
                + " |\n";
    }

    private static String outageTable(Map<Way, List<Cold>> results) {
        StringBuilder md = new StringBuilder();
        md.append("### 레디스 장애(캐시와 레디스 잠금이 모두 죽음) 때 빈 키에 동시 요청 64개\n\n");
        md.append("| 방식 | 원본 호출(회차별) | 요청 p50(ms) | 요청 p99(ms) | 빈 응답 | 오류 |\n");
        md.append("|---|---|---:|---:|---:|---:|\n");
        for (Way way : Way.values()) {
            List<Cold> rounds = results.get(way);
            Bench.Run median = Bench.median(rounds.stream().map(Cold::run).toList());
            md.append("| ")
                    .append(way.label)
                    .append(" | ")
                    .append(origins(rounds))
                    .append(" | ")
                    .append(Bench.fmt(median.p50()))
                    .append(" | ")
                    .append(Bench.fmt(median.p99()))
                    .append(" | ")
                    .append(rounds.stream().mapToInt(Cold::empty).sum())
                    .append(" | ")
                    .append(rounds.stream().mapToInt(c -> c.run().errors()).sum())
                    .append(" |\n");
        }
        return md.toString();
    }

    private static String origins(List<Cold> rounds) {
        return rounds.stream()
                .map(c -> Integer.toString(c.originCalls()))
                .collect(Collectors.joining(", "));
    }

    private static String notes() {
        return String.format(
                "%n서버 두 대(A, B)가 요청을 반씩 받는다. 회차마다 새 리조트 코드(빈 키)와 새 서버 두 대를 만들고, 동시 스레드 %d개가 요청 %d개를 한꺼번에"
                        + " 보낸다. %d회차. 지연은 처리량이 가운데인 회차, 원본 호출과 빈 응답, 오류는 회차별 값과 합이다. 원본은 한 번에 %dms로 둔 가짜 외부"
                        + " API다. 서버 안 조정(같은 키 요청은 수집 하나를 기다림)과 저장소(레디스 스냅샷)는 세 방식이 같고 잠금만 다르다.%n%n"
                        + "잠금을 기다리는 서버는 100ms마다 다시 시도하고, 잡으면 저장소를 다시 읽어 앞선 서버의 값을 쓴다.%n%n"
                        + "잠금 잡고 풀기: 한 스레드가 같은 이름으로 %d번 차례로 잡고 푼 한 쌍의 시간. MySQL은 풀에서 연결을 빌려 GET_LOCK, RELEASE_LOCK을"
                        + " 부르고 돌려준다.%n%n"
                        + "잡은 서버가 사라질 때: 레디스는 운영 ttl(10초)로 잡고 풀지 않는다. MySQL 죽음은 잡은 전용 연결을 끊는다(Connection.abort)."
                        + " MySQL 멈춤은 연결을 둔 채 풀지 않고 %d초까지 본다. 다른 서버는 10ms마다 다시 시도한다.%n%n"
                        + "레디스 장애: 캐시와 레디스 잠금을 아무도 듣지 않는 포트(명령 제한 200ms)에 붙인다. MySQL GET_LOCK은 MySQL이 살아 있어 잠금은 그대로"
                        + " 걸린다.%n",
                THREADS, REQUESTS, ROUNDS, ORIGIN_MS, LOCK_PAIRS, STALL_CAP.toSeconds());
    }

    /** 한 번에 300ms 걸리는 가짜 외부 API. */
    private static final class SlowSource implements ResortWeatherSource {

        private final AtomicInteger calls;

        private SlowSource(AtomicInteger calls) {
            this.calls = calls;
        }

        @Override
        public WeatherSourceType type() {
            return WeatherSourceType.OFFICIAL;
        }

        @Override
        public WeatherReading fetch(Instant now) {
            calls.incrementAndGet();
            try {
                Thread.sleep(ORIGIN_MS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            return new WeatherReading(
                    new BigDecimal("-3.5"),
                    null,
                    now.atOffset(ZoneOffset.ofHours(9)),
                    WeatherSourceType.OFFICIAL);
        }
    }
}
