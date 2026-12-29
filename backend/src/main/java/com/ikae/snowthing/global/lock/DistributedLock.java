package com.ikae.snowthing.global.lock;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 서버 여러 대 사이의 잠금 (IKA-231, ADR-4604). 외부 API를 같은 순간에 서버마다 따로 부르지 않게 할 때 쓴다.
 *
 * <p>정확성을 지키는 잠금이 아니다. 잠금이 풀리거나 레디스가 죽으면 두 서버가 같이 부를 수 있다. 그래도 되는 일(같은 값을 두 번 받기)에만 쓴다.
 *
 * <p>구현은 둘이다. {@link RedisDistributedLock}은 {@code SET NX PX}로 잡고 Lua로 내 토큰일 때만 푼다. {@link #NONE}은
 * 늘 잡았다고 답한다. 캐시 저장소가 서버 메모리면 다른 서버가 받은 값을 볼 수 없어 기다려도 소용이 없으므로 {@link #NONE}을 쓴다.
 */
public interface DistributedLock {

    /** 늘 잡았다고 답하는 잠금. 서버 안 조정만 남는다. */
    DistributedLock NONE = (name, ttl) -> Attempt.ACQUIRED_WITHOUT_LEASE;

    /** 다른 서버가 쥐고 있을 때 다시 시도하는 간격. */
    Duration RETRY_INTERVAL = Duration.ofMillis(100);

    /**
     * 기다리지 않고 한 번 시도한다. 잡았으면 ttl이 지나면 저절로 풀린다. 결과는 try-with-resources로 닫는다. 잡았을 때만 실제로 푼다.
     *
     * @param name 잠금 이름. 레디스 키는 {@code lock:{name}}
     */
    Attempt tryAcquire(String name, Duration ttl);

    /**
     * 잠금을 잡고 loader를 부른다. 같은 이름으로 다른 서버가 쥐고 있으면 {@link #RETRY_INTERVAL}마다 다시 시도한다.
     *
     * <ul>
     *   <li>잡았다: loader를 부르고 끝나면 바로 푼다.
     *   <li>저장소 장애: 잠금 없이 loader를 부른다. 두 번 받는 것은 괜찮지만 못 받는 것은 안 된다.
     *   <li>wait 안에 못 잡았다: whenBusy 결과를 돌려준다. wait가 0이면 한 번만 시도한다.
     * </ul>
     *
     * loader는 잠금을 잡은 뒤 "그새 다른 서버가 받아 두었는지"를 다시 확인해야 한다. 앞선 서버가 끝나서 잠금이 풀린 것인지, 앞선 서버가 죽어서 만료된 것인지
     * 여기서는 알 수 없기 때문이다.
     */
    default <T> T callExclusively(
            String name, Duration ttl, Duration wait, Supplier<T> loader, Supplier<T> whenBusy) {
        long deadline = System.nanoTime() + wait.toNanos();
        while (true) {
            try (Attempt attempt = tryAcquire(name, ttl)) {
                if (attempt.outcome() != Outcome.HELD_ELSEWHERE) {
                    return loader.get();
                }
            }
            long left = deadline - System.nanoTime();
            if (left <= 0) {
                return whenBusy.get();
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(left, RETRY_INTERVAL.toNanos()));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return whenBusy.get();
            }
        }
    }

    enum Outcome {
        /** 잡았다. 닫으면 푼다. */
        ACQUIRED,
        /** 다른 서버가 쥐고 있다. */
        HELD_ELSEWHERE,
        /** 잠금 저장소(레디스)에 묻지 못했다. 잠금 없이 진행한다. */
        UNAVAILABLE
    }

    /** 한 번 시도한 결과. close는 잡았을 때만 풀고, 예외를 던지지 않는다. */
    interface Attempt extends AutoCloseable {

        Attempt ACQUIRED_WITHOUT_LEASE = () -> Outcome.ACQUIRED;
        Attempt HELD_ELSEWHERE = () -> Outcome.HELD_ELSEWHERE;
        Attempt UNAVAILABLE = () -> Outcome.UNAVAILABLE;

        Outcome outcome();

        @Override
        default void close() {}
    }
}
