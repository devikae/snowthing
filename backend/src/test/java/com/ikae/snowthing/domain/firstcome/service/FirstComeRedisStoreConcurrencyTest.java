package com.ikae.snowthing.domain.firstcome.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamOffset;

import com.ikae.snowthing.domain.firstcome.service.FirstComeEntryOutcome.Result;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * 가상 스레드 수백 개가 동시에 신청해도 정원만큼만 당첨되고, 순번이 겹치지 않고, 당첨마다 스트림 항목이 하나씩 생기는지 본다 (IKA-231).
 *
 * <p>이벤트 번호를 테스트마다 무작위로 써서 다른 테스트와 키가 겹치지 않게 한다. 공용 당첨 스트림에는 다른 테스트의 항목이 있을 수 있어 이벤트 번호로 걸러 센다.
 */
class FirstComeRedisStoreConcurrencyTest {

    private StandaloneRedis redis;
    private FirstComeRedisStore store;
    private long eventId;

    @BeforeEach
    void setUp() {
        redis = StandaloneRedis.open();
        store = new FirstComeRedisStore(redis.template());
        eventId = 9_000_000_000L + ThreadLocalRandom.current().nextLong(1_000_000_000L);
    }

    @AfterEach
    void tearDown() {
        try {
            redis.template().delete(FirstComeKeys.entrants(eventId));
            List<MapRecord<String, Object, Object>> mine = winsOfThisEvent();
            mine.forEach(
                    r ->
                            redis.template()
                                    .opsForStream()
                                    .delete(FirstComeKeys.WIN_STREAM, r.getId()));
        } finally {
            redis.close();
        }
    }

    @Test
    void virtualThreadsNeverExceedCapacity() throws Exception {
        int capacity = 100;
        int members = 500;
        long expireAt = Instant.now().plusSeconds(600).toEpochMilli();
        CountDownLatch start = new CountDownLatch(1);

        List<Future<FirstComeEntryOutcome>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 1; i <= members; i++) {
                long memberId = i;
                futures.add(
                        executor.submit(
                                () -> {
                                    start.await();
                                    return store.enter(eventId, memberId, capacity, expireAt);
                                }));
            }
            start.countDown();
        }

        List<FirstComeEntryOutcome> outcomes = new ArrayList<>();
        for (Future<FirstComeEntryOutcome> future : futures) {
            outcomes.add(future.get());
        }
        Map<Result, Long> counts =
                outcomes.stream()
                        .collect(
                                Collectors.groupingBy(
                                        FirstComeEntryOutcome::result, Collectors.counting()));
        assertThat(counts.get(Result.WON)).isEqualTo(capacity);
        assertThat(counts.get(Result.SOLD_OUT)).isEqualTo(members - capacity);
        assertThat(
                        outcomes.stream()
                                .filter(o -> o.result() == Result.WON)
                                .map(FirstComeEntryOutcome::rank)
                                .sorted()
                                .toList())
                .isEqualTo(IntStream.rangeClosed(1, capacity).boxed().toList());
        assertThat(store.taken(eventId)).isEqualTo(capacity);
        assertThat(winsOfThisEvent()).hasSize(capacity);
        assertThat(redis.template().getExpire(FirstComeKeys.entrants(eventId))).isPositive();
    }

    @Test
    void sameMemberMashingTheButtonWinsOnce() throws Exception {
        long expireAt = Instant.now().plusSeconds(600).toEpochMilli();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<FirstComeEntryOutcome>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 200; i++) {
                futures.add(
                        executor.submit(
                                () -> {
                                    start.await();
                                    return store.enter(eventId, 42L, 10, expireAt);
                                }));
            }
            start.countDown();
        }

        int won = 0;
        for (Future<FirstComeEntryOutcome> future : futures) {
            FirstComeEntryOutcome outcome = future.get();
            assertThat(outcome.rank()).isEqualTo(1);
            if (outcome.result() == Result.WON) {
                won++;
            } else {
                assertThat(outcome.result()).isEqualTo(Result.ALREADY_WON);
            }
        }
        assertThat(won).isEqualTo(1);
        assertThat(store.rankOf(eventId, 42L)).isEqualTo(1);
        assertThat(store.rankOf(eventId, 43L)).isNull();
        assertThat(winsOfThisEvent()).hasSize(1);
    }

    private List<MapRecord<String, Object, Object>> winsOfThisEvent() {
        List<MapRecord<String, Object, Object>> all =
                redis.template()
                        .opsForStream()
                        .read(StreamOffset.fromStart(FirstComeKeys.WIN_STREAM));
        if (all == null) {
            return List.of();
        }
        String id = Long.toString(eventId);
        return all.stream().filter(r -> id.equals(r.getValue().get("eventId"))).toList();
    }
}
