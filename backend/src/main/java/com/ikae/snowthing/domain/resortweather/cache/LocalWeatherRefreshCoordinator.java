package com.ikae.snowthing.domain.resortweather.cache;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.resortweather.config.ResortWeatherConfig;
import com.ikae.snowthing.global.lock.DistributedLock;

import lombok.extern.slf4j.Slf4j;

/**
 * 진행 중인 수집을 키별 {@link CompletableFuture}로 공유한다(서버 안). 서버 사이는 {@link DistributedLock}으로
 * 조정한다(IKA-231, ADR-4604).
 *
 * <ul>
 *   <li>서버 안: 같은 키의 동시 요청은 수집 하나를 기다린다. 그래서 서버 간 잠금은 서버마다 키당 한 번만 시도한다.
 *   <li>서버 간: 수집 전에 잠금 {@code lock:{키}}를 잡는다. 다른 서버가 쥐고 있으면 요청 수집은 풀릴 때까지 최대 {@link
 *       #JOIN_TIMEOUT_SECONDS}초 다시 시도하고, 미리 갱신은 건너뛴다. 잠금을 잡은 뒤에는 loader가 그새 받아 둔 값이 있는지 다시 본다.
 *   <li>레디스 장애: 잠금 없이 수집한다. 캐시가 local이면 잠금도 쓰지 않는다({@code DistributedLockConfig}).
 * </ul>
 */
@Slf4j
@Component
public class LocalWeatherRefreshCoordinator implements WeatherRefreshCoordinator {

    /** 공식 소스와 기상청을 차례로 시도하는 최악 시간(각 연결 1초 + 읽기 2초)보다 조금 길다. */
    private static final long JOIN_TIMEOUT_SECONDS = 7;

    /**
     * 수집 최악 시간은 6초(소스 두 곳 × 연결 1초 + 읽기 2초)다. 기다리는 쪽 한도 7초보다 길게, 넉넉히 10초로 둔다. 수집이 이보다 오래 걸리면 잠금이 먼저
     * 풀려 다른 서버가 한 번 더 받을 수 있다. 값을 두 번 받을 뿐 틀린 값이 되지는 않는다. 반대로 잡은 서버가 죽으면 다른 서버는 최대 10초 뒤에 받는다.
     */
    public static final Duration LOCK_TTL = Duration.ofSeconds(10);

    private static final Duration WAIT_FOR_OTHER_SERVER = Duration.ofSeconds(JOIN_TIMEOUT_SECONDS);

    private final ConcurrentMap<String, CompletableFuture<WeatherSnapshot>> inFlight =
            new ConcurrentHashMap<>();
    private final Executor executor;
    private final DistributedLock lock;

    /** 테스트용. 서버 간 잠금 없이 서버 안에서만 합친다. */
    public LocalWeatherRefreshCoordinator(Executor executor) {
        this(executor, DistributedLock.NONE);
    }

    @Autowired
    public LocalWeatherRefreshCoordinator(
            @Qualifier(ResortWeatherConfig.REFRESH_EXECUTOR) Executor executor,
            DistributedLock lock) {
        this.executor = executor;
        this.lock = lock;
    }

    @Override
    public WeatherSnapshot loadNow(String key, Supplier<WeatherSnapshot> loader) {
        CompletableFuture<WeatherSnapshot> mine = new CompletableFuture<>();
        CompletableFuture<WeatherSnapshot> running = inFlight.putIfAbsent(key, mine);
        if (running != null) {
            return await(running);
        }
        run(key, mine, acrossServers(key, loader, WAIT_FOR_OTHER_SERVER));
        return await(mine);
    }

    @Override
    public void refreshInBackground(String key, Supplier<WeatherSnapshot> loader) {
        CompletableFuture<WeatherSnapshot> mine = new CompletableFuture<>();
        if (inFlight.putIfAbsent(key, mine) != null) {
            return;
        }
        try {
            // 다른 서버가 받고 있으면 기다리지 않는다. 저장된 값은 아직 쓸 수 있고, 받은 결과는 전역 캐시로 온다.
            executor.execute(() -> run(key, mine, acrossServers(key, loader, Duration.ZERO)));
        } catch (RejectedExecutionException exception) {
            inFlight.remove(key, mine);
            mine.complete(null);
            log.debug("기온 미리 갱신을 건너뜁니다. 실행기가 가득 찼습니다. key={}", key);
        }
    }

    /** 서버 간 잠금을 잡고 loader를 부른다. wait 안에 못 잡으면 null. */
    private Supplier<WeatherSnapshot> acrossServers(
            String key, Supplier<WeatherSnapshot> loader, Duration wait) {
        return () -> lock.callExclusively(key, LOCK_TTL, wait, loader, () -> null);
    }

    private void run(
            String key,
            CompletableFuture<WeatherSnapshot> future,
            Supplier<WeatherSnapshot> loader) {
        try {
            future.complete(loader.get());
        } catch (RuntimeException exception) {
            future.completeExceptionally(exception);
        } finally {
            inFlight.remove(key, future);
        }
    }

    private WeatherSnapshot await(CompletableFuture<WeatherSnapshot> future) {
        try {
            return future.get(JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | TimeoutException exception) {
            return null;
        }
    }
}
