package com.ikae.snowthing.domain.point.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import com.ikae.snowthing.domain.point.service.PointOutboxWriter;

/** 하루 첫 로그인 적재의 프로세스 안 중복 제거 (IKA-232). 쓰기는 가짜 writer로 세고, 작업 스레드는 부른 스레드에서 바로 돈다. */
class DailyLoginPointRecorderTest {

    private static final long MEMBER = 132L;
    // 2026-12-15 23:59:30 KST
    private static final Instant LATE = Instant.parse("2026-12-15T14:59:30Z");

    private final PointOutboxWriter writer = mock(PointOutboxWriter.class);
    private final MutableClock clock = new MutableClock(LATE);
    private final DirectExecutor executor = new DirectExecutor();

    private DailyLoginPointRecorder recorder(boolean enabled) {
        return new DailyLoginPointRecorder(writer, clock, enabled, executor, false);
    }

    @Test
    @DisplayName("꺼져 있으면 아무것도 쓰지 않는다")
    void disabled() {
        recorder(false).onAuthenticatedRequest(MEMBER);
        verify(writer, never()).dailyLogin(anyLong(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("같은 KST 날짜에는 한 번만 쓰고, 자정을 넘기면 다시 한 번 쓴다. 시각은 요청을 받은 KST 시각이다")
    void oncePerKstDay() {
        DailyLoginPointRecorder recorder = recorder(true);
        for (int i = 0; i < 50; i++) {
            recorder.onAuthenticatedRequest(MEMBER);
        }
        clock.set(LATE.plusSeconds(60)); // 2026-12-16 00:00:30 KST
        recorder.onAuthenticatedRequest(MEMBER);
        recorder.onAuthenticatedRequest(MEMBER);

        verify(writer).dailyLogin(MEMBER, LocalDateTime.of(2026, 12, 15, 23, 59, 30));
        verify(writer).dailyLogin(MEMBER, LocalDateTime.of(2026, 12, 16, 0, 0, 30));
        verify(writer, times(2)).dailyLogin(eq(MEMBER), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("쓰기가 실패하면 요청으로 예외를 올리지 않고, 다음 요청에서 다시 쓴다")
    void writeFailureRetriesOnNextRequest() {
        DailyLoginPointRecorder recorder = recorder(true);
        doThrow(new QueryTimeoutException("db down"))
                .doNothing()
                .when(writer)
                .dailyLogin(eq(MEMBER), org.mockito.ArgumentMatchers.any());

        recorder.onAuthenticatedRequest(MEMBER);
        recorder.onAuthenticatedRequest(MEMBER);
        recorder.onAuthenticatedRequest(MEMBER);

        verify(writer, times(2)).dailyLogin(eq(MEMBER), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("작업 큐가 차서 거절되면 요청은 그대로 지나가고, 다음 요청에서 다시 쓴다")
    void rejectedRetriesOnNextRequest() {
        DailyLoginPointRecorder recorder = recorder(true);
        executor.reject.set(true);
        recorder.onAuthenticatedRequest(MEMBER);
        executor.reject.set(false);
        recorder.onAuthenticatedRequest(MEMBER);
        recorder.onAuthenticatedRequest(MEMBER);

        verify(writer, times(1)).dailyLogin(eq(MEMBER), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("같은 회원의 요청 64개가 동시에 와도 쓰기는 한 번이다")
    void concurrentRequestsWriteOnce() throws Exception {
        DailyLoginPointRecorder recorder = recorder(true);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<?>> futures =
                    java.util.stream.IntStream.range(0, 64)
                            .<java.util.concurrent.Future<?>>mapToObj(
                                    i ->
                                            pool.submit(
                                                    () -> {
                                                        start.await();
                                                        recorder.onAuthenticatedRequest(MEMBER);
                                                        return null;
                                                    }))
                            .toList();
            start.countDown();
            for (java.util.concurrent.Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        verify(writer, times(1)).dailyLogin(eq(MEMBER), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("eventId는 point-service LoginAccrual.eventIdFor와 같은 계약 값이다")
    void eventIdContract() {
        assertThat(PointOutboxWriter.dailyLoginEventId(132L, java.time.LocalDate.of(2026, 12, 15)))
                .isEqualTo("f2b1744a-21ad-3b7b-b6c0-aac926e7b185");
    }

    /** 부른 스레드에서 바로 실행한다. reject가 켜져 있으면 큐가 찬 것처럼 거절한다. */
    private static final class DirectExecutor extends AbstractExecutorService {
        final AtomicBoolean reject = new AtomicBoolean();

        @Override
        public void execute(Runnable command) {
            if (reject.get()) {
                throw new RejectedExecutionException("full");
            }
            command.run();
        }

        @Override
        public void shutdown() {}

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;

        MutableClock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        void set(Instant instant) {
            now.set(instant);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            MutableClock self = this;
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return zone;
                }

                @Override
                public Clock withZone(ZoneId other) {
                    return self.withZone(other);
                }

                @Override
                public Instant instant() {
                    return self.instant();
                }
            };
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
