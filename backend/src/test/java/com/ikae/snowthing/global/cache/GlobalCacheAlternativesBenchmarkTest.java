package com.ikae.snowthing.global.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.support.Bench;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * ADR-4603 측정: 서버 두 대가 같은 값을 읽을 때 캐시를 어디에 둘지 비교한다 (IKA-231).
 *
 * <p>값은 리조트 13곳의 주간 날씨처럼 생긴 객체다. 원본(외부 날씨 API)은 한 번 부르는 데 {@value #ORIGIN_MS}ms가 걸린다고 두고 호출 수를 센다.
 * 서버 A, B가 읽기를 반씩 나눈다.
 *
 * <p>잰 것: 읽기 처리량과 지연, 처음 채울 때 원본 호출 수, 값이 바뀐 뒤 다른 서버가 낡은 값을 돌려준 횟수, 레디스가 죽었을 때 읽기 지연과 오류.
 *
 * <p>실행: {@code ./gradlew test -PincludeBenchmark --tests '*GlobalCacheAlternativesBenchmarkTest'}.
 * 결과는 build/benchmark/global-cache.md.
 */
@Tag("benchmark")
class GlobalCacheAlternativesBenchmarkTest {

    static final int KEYS = 13;
    static final int READS = 20_000;
    static final int NO_CACHE_READS = 1_000;
    static final int THREADS = 64;
    static final long ORIGIN_MS = 50;
    static final int ROUNDS = 3;
    static final Duration TTL = Duration.ofMinutes(10);

    /** 캐시에 두는 값. 실제 주간 날씨 스냅샷처럼 리조트 이름과 7일치 숫자를 담는다. */
    public record Forecast(String resort, int version, List<Integer> highs, List<Integer> lows) {}

    private static StandaloneRedis redis;

    private static final AtomicInteger originCalls = new AtomicInteger();
    private static volatile int originVersion = 1;

    @BeforeAll
    static void setUp() {
        redis = StandaloneRedis.open();
    }

    @AfterAll
    static void tearDown() {
        try {
            for (int k = 0; k < KEYS; k++) {
                redis.template().delete(RedisCacheStore.KEY_PREFIX + key(k));
            }
        } finally {
            redis.close();
        }
    }

    static String key(int k) {
        return "bench-forecast:v1:" + k;
    }

    static Forecast origin(int k) {
        originCalls.incrementAndGet();
        try {
            Thread.sleep(ORIGIN_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return new Forecast(
                "resort-" + k,
                originVersion,
                List.of(1, 2, 3, 4, 5, 6, 7),
                List.of(-7, -6, -5, -4, -3, -2, -1));
    }

    /** 서버 두 대. 없음(null)이면 캐시 없이 매번 원본. */
    record Pair(GlobalCache a, GlobalCache b) {
        Forecast read(int i) {
            int k = i % KEYS;
            GlobalCache cache = (i & 1) == 0 ? a : b;
            if (cache == null) {
                return origin(k);
            }
            return cache.getOrLoad(key(k), Forecast.class, TTL, () -> origin(k));
        }
    }

    private static Pair local() {
        return new Pair(
                new TieredGlobalCache(
                        null, new LocalCacheStore(), GlobalCache.Store.LOCAL, System::nanoTime),
                new TieredGlobalCache(
                        null, new LocalCacheStore(), GlobalCache.Store.LOCAL, System::nanoTime));
    }

    private static Pair shared(StandaloneRedis r) {
        RedisCacheStore store = new RedisCacheStore(r.template());
        return new Pair(
                new TieredGlobalCache(
                        store, new LocalCacheStore(), GlobalCache.Store.REDIS, System::nanoTime),
                new TieredGlobalCache(
                        store, new LocalCacheStore(), GlobalCache.Store.REDIS, System::nanoTime));
    }

    private static void clearRedis() {
        for (int k = 0; k < KEYS; k++) {
            redis.template().delete(RedisCacheStore.KEY_PREFIX + key(k));
        }
    }

    @Test
    void compareCachePlacement() throws Exception {
        StringBuilder md = new StringBuilder();
        md.append(
                "| 방식 | 읽기 처리량(건/초) | p50(ms) | p99(ms) | 최대(ms) | 처음 채울 때 원본 호출 | 값이 바뀐 뒤 다른 서버의 낡은 응답 | 레디스 장애 때 읽기"
                        + " p99(ms) | 레디스 장애 때 오류 |\n");
        md.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|\n");

        Map<String, java.util.function.Supplier<Pair>> ways = new LinkedHashMap<>();
        ways.put("레디스 글로벌 캐시(채택)", () -> shared(redis));
        ways.put("서버 메모리 캐시(Caffeine, 서버마다)", GlobalCacheAlternativesBenchmarkTest::local);
        ways.put("캐시 없음(매번 원본)", () -> new Pair(null, null));

        Map<String, Integer> staleByWay = new LinkedHashMap<>();
        for (var entry : ways.entrySet()) {
            String name = entry.getKey();
            boolean none = name.startsWith("캐시 없음");
            int reads = none ? NO_CACHE_READS : READS;

            // 처음 채우기: 빈 캐시에서 한 번 돌린 원본 호출 수(동시에 비어 있으면 여러 번 부를 수 있다).
            clearRedis();
            originVersion = 1;
            originCalls.set(0);
            Pair cold = entry.getValue().get();
            Bench.run(reads, THREADS, cold::read);
            int coldCalls = originCalls.get();

            List<Bench.Run> runs = new ArrayList<>();
            for (int round = 0; round < ROUNDS; round++) {
                runs.add(Bench.run(reads, THREADS, cold::read));
            }
            Bench.Run r = Bench.median(runs);

            // 값이 바뀐다: 원본이 2판이 되고, 바꾼 서버(A)는 자기 캐시를 지우고 다시 읽는다. B가 1,000번 읽는 동안 1판을 몇 번 돌려주나.
            String stale = "해당 없음";
            if (!none) {
                originVersion = 2;
                cold.a().evict(key(0));
                cold.read(0);
                int old = 0;
                for (int i = 0; i < 1_000; i++) {
                    Forecast f = cold.b().getOrLoad(key(0), Forecast.class, TTL, () -> origin(0));
                    if (f.version() == 1) {
                        old++;
                    }
                }
                staleByWay.put(name, old);
                stale = old + " / 1000";
            }

            String outageP99 = "해당 없음";
            String outageErrors = "해당 없음";
            if (name.startsWith("레디스")) {
                try (StandaloneRedis down = StandaloneRedis.unreachable()) {
                    Pair broken = shared(down);
                    Bench.Run o = Bench.run(READS, THREADS, broken::read);
                    outageP99 = Bench.fmt(o.p99());
                    outageErrors = Integer.toString(o.errors());
                }
            }

            md.append("| ")
                    .append(name)
                    .append(" | ")
                    .append(Bench.fmt(r.throughput()))
                    .append(" | ")
                    .append(Bench.fmt(r.p50()))
                    .append(" | ")
                    .append(Bench.fmt(r.p99()))
                    .append(" | ")
                    .append(Bench.fmt(r.max()))
                    .append(" | ")
                    .append(coldCalls)
                    .append(" | ")
                    .append(stale)
                    .append(" | ")
                    .append(outageP99)
                    .append(" | ")
                    .append(outageErrors)
                    .append(" |\n");
        }
        md.append(
                String.format(
                        "%n서버 두 대(A, B)가 읽기를 반씩 나눈다. 키 %d개(리조트 13곳), 동시 스레드 %d, 읽기 %d건(캐시 없음은 %d건), TTL 10분. 원본은 한"
                                + " 번에 %dms로 둔 가짜 외부 API다. 처리량과 지연은 채운 뒤 %d번 재서 가운데 회차다.%n%n"
                                + "처음 채울 때 원본 호출: 빈 캐시에서 첫 회차 동안 원본을 부른 횟수. 키마다 한 번이 이상적이다.%n%n"
                                + "낡은 응답: 원본이 바뀌고 A가 자기 캐시를 지운 뒤, B가 같은 키를 1,000번 읽는 동안 이전 값을 돌려준 횟수.%n%n"
                                + "레디스 장애: 아무도 듣지 않는 포트(명령 제한 200ms)에 붙여 읽기 %d건. 레디스가 실패하면 30초 동안 서버 메모리로 넘어간다.%n",
                        KEYS, THREADS, READS, NO_CACHE_READS, ORIGIN_MS, ROUNDS, READS));
        Bench.report("global-cache", md.toString());

        assertThat(staleByWay.get("레디스 글로벌 캐시(채택)")).isZero();
    }
}
