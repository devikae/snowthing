package com.ikae.snowthing.point.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntConsumer;

/**
 * ADR 성능 측정용 부하 도구. 백엔드 support/Bench(IKA-231)와 같은 코드다 (IKA-232). 작업 {@code ops}개를 스레드 {@code
 * threads}개가 나눠 동시에 실행하고 작업마다 걸린 시간을 잰다.
 *
 * <p>결과는 {@code build/benchmark/} 아래 마크다운 표로 남겨 ADR에 옮긴다.
 */
public final class Bench {

    private Bench() {}

    /** 한 번 돌린 결과. 지연은 밀리초. */
    public record Run(
            int ops, int errors, double seconds, double p50, double p95, double p99, double max) {

        public double throughput() {
            return ops / seconds;
        }
    }

    /** 모든 스레드가 준비된 뒤 한꺼번에 시작한다. {@code op}는 0부터 ops-1까지의 번호를 받는다. 예외는 오류로 센다. */
    public static Run run(int ops, int threads, IntConsumer op) throws Exception {
        long[] nanos = new long[ops];
        AtomicInteger next = new AtomicInteger();
        AtomicInteger errors = new AtomicInteger();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicLong firstError = new AtomicLong();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    go.await();
                                    int i;
                                    while ((i = next.getAndIncrement()) < ops) {
                                        long start = System.nanoTime();
                                        try {
                                            op.accept(i);
                                        } catch (RuntimeException e) {
                                            if (errors.getAndIncrement() == 0) {
                                                firstError.set(1);
                                                System.err.println("bench error: " + e);
                                            }
                                        }
                                        nanos[i] = System.nanoTime() - start;
                                    }
                                    return null;
                                }));
            }
            ready.await();
            long started = System.nanoTime();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
            double seconds = (System.nanoTime() - started) / 1e9;
            return summarize(nanos, errors.get(), seconds);
        } finally {
            pool.shutdownNow();
        }
    }

    /** 이미 모아 둔 지연(나노초)으로 결과를 만든다. */
    public static Run summarize(long[] nanos, int errors, double seconds) {
        long[] sorted = nanos.clone();
        Arrays.sort(sorted);
        return new Run(
                sorted.length,
                errors,
                seconds,
                pct(sorted, 50),
                pct(sorted, 95),
                pct(sorted, 99),
                sorted.length == 0 ? 0 : sorted[sorted.length - 1] / 1e6);
    }

    private static double pct(long[] sorted, int p) {
        if (sorted.length == 0) {
            return 0;
        }
        int index = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, index)] / 1e6;
    }

    /** 여러 번 돌린 결과 중 처리량이 가운데인 것. */
    public static Run median(List<Run> runs) {
        List<Run> sorted = new ArrayList<>(runs);
        sorted.sort(Comparator.comparingDouble(Run::throughput));
        return sorted.get(sorted.size() / 2);
    }

    public static String fmt(double value) {
        if (value >= 100) {
            return String.format(Locale.ROOT, "%,.0f", value);
        }
        if (value >= 1) {
            return String.format(Locale.ROOT, "%.1f", value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** {@code build/benchmark/<name>.md}에 쓰고 표준 출력에도 남긴다. */
    public static void report(String name, String markdown) throws IOException {
        Path dir = Path.of("build", "benchmark");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(name + ".md"), markdown, StandardCharsets.UTF_8);
        System.out.println("==== benchmark " + name + " ====\n" + markdown);
    }
}
