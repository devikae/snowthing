package com.ikae.snowthing.domain.firstcome.stream;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamOffset;

import com.ikae.snowthing.domain.firstcome.config.FirstComeProperties;
import com.ikae.snowthing.support.StandaloneRedis;

/**
 * 당첨 스트림 소비자: 적으면 ACK하고 지우는지, 적다 죽은 항목을 다른 서버가 가져가는지, 계속 안 되는 항목을 격리하는지 본다 (IKA-231).
 *
 * <p>스트림 키를 테스트마다 새로 써서 다른 테스트와 섞이지 않는다.
 */
class FirstComeWinConsumerTest {

    private final String stream = "test:first-come:" + UUID.randomUUID();
    private final String dead = stream + ":dead";
    private final String group = "recorder";
    private StandaloneRedis redis;
    private FakeWriter writer;

    @BeforeEach
    void setUp() {
        redis = StandaloneRedis.open();
        writer = new FakeWriter();
    }

    @AfterEach
    void tearDown() {
        try {
            redis.template().delete(List.of(stream, dead));
        } finally {
            redis.close();
        }
    }

    @Test
    void recordsAcknowledgesAndDeletesEntries() {
        FirstComeWinConsumer consumer = consumer("a", Duration.ofSeconds(30), 5);
        consumer.ensureGroup();
        addWin(1, 100, 1);
        addWin(1, 101, 2);

        assertThat(consumer.poll()).isEqualTo(2);

        assertThat(writer.recorded).containsOnlyKeys("1:100", "1:101");
        assertThat(redis.template().opsForStream().size(stream)).isZero();
        assertThat(redis.template().opsForStream().pending(stream, group).getTotalPendingMessages())
                .isZero();
        // 같은 항목이 다시 와도(재전달) 한 번만 남는다.
        addWin(1, 100, 1);
        assertThat(consumer.poll()).isEqualTo(1);
        assertThat(writer.recorded).hasSize(2);
        assertThat(redis.template().opsForStream().size(stream)).isZero();
    }

    @Test
    void oneScheduledTickKeepsReadingWhileBatchesAreFull() {
        // batch 5, 한 회차 최대 20번 = 100건. 120건을 넣으면 한 번에 100건, 다음 회차에 20건.
        FirstComeWinConsumer consumer = consumer("a", Duration.ofSeconds(30), 5, 5);
        consumer.ensureGroup();
        for (int i = 1; i <= 120; i++) {
            addWin(4, 400 + i, i);
        }

        consumer.scheduledPoll();
        assertThat(writer.recorded).hasSize(5 * FirstComeWinConsumer.MAX_ROUNDS_PER_TICK);

        consumer.scheduledPoll();
        assertThat(writer.recorded).hasSize(120);
        assertThat(redis.template().opsForStream().size(stream)).isZero();
    }

    @Test
    void anotherConsumerClaimsEntriesLeftByAFailedOne() throws Exception {
        FirstComeWinConsumer crashed = consumer("crashed", Duration.ofMillis(100), 5);
        crashed.ensureGroup();
        addWin(2, 200, 1);

        // DB가 실패해서 ACK하지 못한 채 남는다.
        writer.failing.set(true);
        assertThat(crashed.poll()).isZero();
        assertThat(redis.template().opsForStream().pending(stream, group).getTotalPendingMessages())
                .isEqualTo(1);

        writer.failing.set(false);
        FirstComeWinConsumer survivor = consumer("survivor", Duration.ofMillis(100), 5);
        // 아직 쉰 시간이 짧으면 가져가지 않는다.
        assertThat(survivor.poll()).isZero();
        Thread.sleep(200);
        assertThat(survivor.poll()).isEqualTo(1);

        assertThat(writer.recorded).containsOnlyKeys("2:200");
        assertThat(redis.template().opsForStream().size(stream)).isZero();
        assertThat(redis.template().opsForStream().pending(stream, group).getTotalPendingMessages())
                .isZero();
    }

    @Test
    void movesPoisonEntriesToDeadStream() throws Exception {
        FirstComeWinConsumer consumer = consumer("a", Duration.ofMillis(50), 2);
        consumer.ensureGroup();
        addWin(3, 300, 1);
        redis.template().opsForStream().add(stream, Map.of("eventId", "3", "memberId", "x"));
        writer.failing.set(true);

        // 읽을 수 없는 항목은 바로 격리, 저장 실패 항목은 남는다.
        consumer.poll();
        assertThat(redis.template().opsForStream().size(dead)).isEqualTo(1);

        // 두 번째 전달(재처리)도 실패한다.
        Thread.sleep(100);
        consumer.poll();
        // 전달 횟수가 2가 되면 격리한다.
        Thread.sleep(100);
        consumer.poll();

        assertThat(redis.template().opsForStream().size(stream)).isZero();
        List<MapRecord<String, Object, Object>> deadEntries =
                redis.template().opsForStream().read(StreamOffset.fromStart(dead));
        assertThat(deadEntries).hasSize(2);
        assertThat(deadEntries)
                .anySatisfy(
                        r ->
                                assertThat(r.getValue().get("reason").toString())
                                        .startsWith("max deliveries"));
        assertThat(deadEntries)
                .anySatisfy(
                        r -> assertThat(r.getValue().get("reason").toString()).startsWith("parse"));
        assertThat(writer.recorded).isEmpty();
    }

    @Test
    void conflictingRankGoesToDeadStream() {
        FirstComeWinConsumer consumer = consumer("a", Duration.ofSeconds(30), 5);
        consumer.ensureGroup();
        addWin(4, 400, 1);
        addWin(4, 401, 1);

        consumer.poll();

        assertThat(writer.recorded).containsOnlyKeys("4:400");
        assertThat(redis.template().opsForStream().size(dead)).isEqualTo(1);
        assertThat(redis.template().opsForStream().size(stream)).isZero();
    }

    @Test
    void creatingGroupTwiceIsFine() {
        FirstComeWinConsumer consumer = consumer("a", Duration.ofSeconds(30), 5);
        consumer.ensureGroup();
        consumer("b", Duration.ofSeconds(30), 5).ensureGroup();
        assertThat(consumer.poll()).isZero();
    }

    private FirstComeWinConsumer consumer(String name, Duration idle, int maxDeliveries) {
        return consumer(name, idle, maxDeliveries, 50);
    }

    private FirstComeWinConsumer consumer(
            String name, Duration idle, int maxDeliveries, int batchSize) {
        return new FirstComeWinConsumer(
                redis.template(),
                writer,
                new FirstComeProperties(true, idle, maxDeliveries, batchSize),
                stream,
                dead,
                group,
                name);
    }

    private void addWin(long eventId, long memberId, int rank) {
        redis.template()
                .opsForStream()
                .add(
                        stream,
                        Map.of(
                                "eventId", Long.toString(eventId),
                                "memberId", Long.toString(memberId),
                                "rank", Integer.toString(rank),
                                "wonAt", Long.toString(System.currentTimeMillis())));
    }

    /** MySQL 대신 메모리에 적는다. UNIQUE(이벤트, 회원), UNIQUE(이벤트, 순번)을 흉내 낸다. */
    private static final class FakeWriter implements FirstComeWinWriter {
        final Map<String, FirstComeWin> recorded = new ConcurrentHashMap<>();
        final Map<String, String> ranks = new ConcurrentHashMap<>();
        final AtomicBoolean failing = new AtomicBoolean();

        @Override
        public synchronized Result write(FirstComeWin win) {
            if (failing.get()) {
                throw new IllegalStateException("db down");
            }
            String member = win.eventId() + ":" + win.memberId();
            if (recorded.containsKey(member)) {
                return Result.ALREADY_RECORDED;
            }
            String rank = win.eventId() + "#" + win.rank();
            if (ranks.containsKey(rank)) {
                return Result.CONFLICT;
            }
            recorded.put(member, win);
            ranks.put(rank, member);
            return Result.RECORDED;
        }
    }
}
