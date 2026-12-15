package com.ikae.snowthing.point.ranking;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * 레디스가 실패한 뒤 잠시 레디스를 부르지 않게 하는 문 (IKA-232). 실패하면 backoff 동안 닫혀 조회는 DB로 가고 적립 반영은 건너뛴다. 건너뛴 반영은 다음
 * 재구성(10분마다)이 고친다.
 *
 * <p>닫아 두지 않으면 레디스가 멈춘 동안 조회와 적립마다 명령 제한 시간(200ms)을 기다린다. 소비자 스레드는 하나라 적립이 초당 다섯 건으로 느려진다.
 *
 * <p>경고 로그는 1분에 한 번만 남기도록 시각을 함께 기억한다.
 */
final class RedisGate {

    private static final long WARN_INTERVAL_NANOS = Duration.ofMinutes(1).toNanos();

    private final long backoffNanos;
    private final LongSupplier nanoTime;
    private final AtomicLong closedUntil = new AtomicLong(Long.MIN_VALUE);
    private final AtomicLong lastWarn = new AtomicLong(Long.MIN_VALUE);

    RedisGate(Duration backoff) {
        this(backoff, System::nanoTime);
    }

    RedisGate(Duration backoff, LongSupplier nanoTime) {
        this.backoffNanos = backoff.toNanos();
        this.nanoTime = nanoTime;
    }

    boolean open() {
        long until = closedUntil.get();
        return until == Long.MIN_VALUE || nanoTime.getAsLong() - until >= 0;
    }

    /** 문을 닫는다. 이번 실패를 경고로 남길 차례면 true다. */
    boolean trip() {
        long now = nanoTime.getAsLong();
        closedUntil.set(now + backoffNanos);
        long last = lastWarn.get();
        return (last == Long.MIN_VALUE || now - last >= WARN_INTERVAL_NANOS)
                && lastWarn.compareAndSet(last, now);
    }
}
