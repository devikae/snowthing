package com.ikae.snowthing.domain.point.attendance;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;

import lombok.extern.slf4j.Slf4j;

/**
 * 하루 첫 로그인 10포인트 (IKA-232, ADR-4702). 로그인한 회원의 요청이 올 때마다 불리고, KST 날짜마다 한 번만 point_outbox에 출석 적립 요청을
 * 쓴다.
 *
 * <p>요청을 느리게 하거나 실패시키지 않는다.
 *
 * <ul>
 *   <li>프로세스 안 캐시(Caffeine, 최대 {@value #CACHE_SIZE}명)가 "오늘 이미 썼다"를 기억한다. 오늘 두 번째 요청부터는 캐시 조회 한 번으로
 *       끝난다.
 *   <li>그날 처음 보는 회원이면 쓰기를 작업 스레드 하나에 넘기고 바로 돌아온다. 큐(최대 {@value #QUEUE_SIZE}건)가 차면 버리고 캐시를 지워 다음
 *       요청에서 다시 시도한다.
 *   <li>쓰기가 실패해도 캐시를 지워 다음 요청에서 다시 시도한다. 예외는 요청으로 올리지 않는다.
 * </ul>
 *
 * <p>캐시는 서버마다 따로라 서버가 둘이면 같은 회원이 하루에 행을 두 번 쓰려 할 수 있다. eventId가 회원과 날짜로 정해져 point_outbox의 유일 키에서
 * 하나로 합쳐지고, point-service도 같은 eventId를 한 번만 적립한다. 캐시에서 밀려난 회원도 같은 이유로 두 번 적립되지 않는다.
 */
@Slf4j
@Component
public class DailyLoginPointRecorder {

    static final int CACHE_SIZE = 100_000;
    static final int QUEUE_SIZE = 10_000;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final Duration WARN_INTERVAL = Duration.ofMinutes(1);

    private final PointOutboxWriter writer;
    private final Clock clock;
    private final boolean enabled;
    private final ExecutorService executor;
    private final boolean ownsExecutor;
    private final Cache<Long, LocalDate> written =
            Caffeine.newBuilder()
                    .maximumSize(CACHE_SIZE)
                    // 날짜가 바뀐 뒤에는 어차피 새 날짜로 덮어쓴다. 오래 안 오는 회원 자리만 비운다.
                    .expireAfterWrite(Duration.ofHours(25))
                    .build();
    private final AtomicLong lastWarnAt = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();

    @Autowired
    public DailyLoginPointRecorder(
            PointOutboxWriter writer,
            Clock clock,
            @Value("${snowthing.point.attendance.enabled:false}") boolean enabled) {
        this(writer, clock, enabled, newExecutor(), true);
    }

    DailyLoginPointRecorder(
            PointOutboxWriter writer,
            Clock clock,
            boolean enabled,
            ExecutorService executor,
            boolean ownsExecutor) {
        this.writer = writer;
        this.clock = clock;
        this.enabled = enabled;
        this.executor = executor;
        this.ownsExecutor = ownsExecutor;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** 로그인한 회원의 요청마다 부른다. 예외를 던지지 않는다. */
    public void onAuthenticatedRequest(long memberId) {
        if (!enabled) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock.withZone(KST));
        LocalDate today = now.toLocalDate();
        // put이 돌려준 이전 값이 오늘이면 이미 누가 썼거나 쓰는 중이다. 동시에 온 두 요청 중 하나만 null이나 어제를 받는다.
        LocalDate previous = written.asMap().put(memberId, today);
        if (today.equals(previous)) {
            return;
        }
        try {
            executor.execute(() -> write(memberId, now, today));
        } catch (RejectedExecutionException rejected) {
            forget(memberId, today);
            long count = dropped.incrementAndGet();
            warnOccasionally("queue full", memberId, count);
        }
    }

    private void write(long memberId, LocalDateTime occurredAt, LocalDate today) {
        try {
            writer.dailyLogin(memberId, occurredAt);
        } catch (RuntimeException failure) {
            forget(memberId, today);
            warnOccasionally(failure.getClass().getSimpleName(), memberId, dropped.get());
        }
    }

    private void forget(long memberId, LocalDate today) {
        written.asMap().remove(memberId, today);
    }

    private void warnOccasionally(String reason, long memberId, long droppedSoFar) {
        long now = System.nanoTime();
        long last = lastWarnAt.get();
        if (last != 0 && now - last < WARN_INTERVAL.toNanos()) {
            return;
        }
        if (lastWarnAt.compareAndSet(last, now)) {
            log.warn(
                    "daily login point not enqueued, retried on next request: reason={},"
                            + " memberId={}, droppedSoFar={}",
                    reason,
                    memberId,
                    droppedSoFar);
        }
    }

    private static ExecutorService newExecutor() {
        ThreadPoolExecutor executor =
                new ThreadPoolExecutor(
                        1,
                        1,
                        0L,
                        TimeUnit.MILLISECONDS,
                        new ArrayBlockingQueue<>(QUEUE_SIZE),
                        runnable -> {
                            Thread thread = new Thread(runnable, "point-attendance");
                            thread.setDaemon(true);
                            return thread;
                        },
                        new ThreadPoolExecutor.AbortPolicy());
        return executor;
    }

    /** 남은 쓰기는 최대 5초 기다린다. 못 쓴 회원은 다음 기동 뒤 첫 요청에서 다시 쓴다. */
    @PreDestroy
    void shutdown() throws InterruptedException {
        if (!ownsExecutor) {
            return;
        }
        executor.shutdown();
        if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }
}
