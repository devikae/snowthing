package com.ikae.snowthing.domain.firstcome.stream;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.firstcome.config.FirstComeProperties;
import com.ikae.snowthing.domain.firstcome.service.FirstComeKeys;

/**
 * 당첨 스트림을 소비자 그룹으로 읽어 MySQL에 적는다 (IKA-231).
 *
 * <p>한 번 돌 때 하는 일:
 *
 * <ol>
 *   <li>오래 ACK되지 않은 항목(다른 서버가 읽고 죽었거나, 적다가 DB가 실패한 것)을 XPENDING으로 찾아 XCLAIM으로 가져온다. 여러 번 전달했고 생긴 지
 *       {@link #DEFAULT_DEAD_AFTER}가 지나도 안 되면 격리 스트림으로 옮긴다. DB가 몇 분 죽은 것만으로 정상 당첨을 격리하지 않게 하려는 것이다.
 *   <li>새 항목을 XREADGROUP으로 읽는다. 막고 기다리지 않는다(레디스 시간 초과가 200ms라서). 대신 1초마다 돈다.
 *   <li>적고 나면 XACK, XDEL. 적은 항목은 스트림에서 지운다. 스트림 길이를 MAXLEN으로 자르지 않는 것은 ACK 전 항목까지 잘릴 수 있어서다.
 * </ol>
 *
 * <p>서버가 여러 대면 서버마다 소비자 이름이 다르고, 같은 그룹이라 한 항목은 한 서버만 받는다.
 *
 * <p>저장소(DB)가 실패하면 그 자리에서 이번 회차를 멈춘다. 건마다 커넥션 대기 시간(30초)을 기다리며 공용 스케줄러 스레드를 오래 잡지 않게 하려는 것이다.
 *
 * <p>레디스가 실패하면 이번 회차를 건너뛰고 1분에 한 번만 WARN을 남긴다. 항목은 레디스에 남아 있으니 회복되면 이어서 처리한다.
 */
@Component
public class FirstComeWinConsumer {

    /** 스케줄 한 번에 연달아 읽는 최대 회차. batch-size 50이면 한 번에 1,000건까지 기록한다. */
    static final int MAX_ROUNDS_PER_TICK = 20;

    private static final Logger log = LoggerFactory.getLogger(FirstComeWinConsumer.class);

    /** 전달 횟수를 넘겨도 생긴 지 이만큼 지나야 격리한다. 파싱 실패와 순번 충돌은 바로 격리한다. */
    static final Duration DEFAULT_DEAD_AFTER = Duration.ofHours(1);

    private static final long WARN_INTERVAL_MILLIS = 60_000;

    private final StringRedisTemplate redis;
    private final FirstComeWinWriter writer;
    private final FirstComeProperties properties;
    private final String streamKey;
    private final String deadKey;
    private final String group;
    private final String consumerName;
    private final Duration deadAfter;

    private volatile boolean groupReady;
    private final AtomicLong lastWarnAt = new AtomicLong();
    private final AtomicLong suppressedWarns = new AtomicLong();

    @Autowired
    public FirstComeWinConsumer(
            StringRedisTemplate redis, FirstComeWinWriter writer, FirstComeProperties properties) {
        this(
                redis,
                writer,
                properties,
                FirstComeKeys.WIN_STREAM,
                FirstComeKeys.DEAD_STREAM,
                FirstComeKeys.RECORDER_GROUP,
                defaultConsumerName(),
                DEFAULT_DEAD_AFTER);
    }

    /** 테스트에서 키와 소비자 이름을 바꿔 쓴다. */
    public FirstComeWinConsumer(
            StringRedisTemplate redis,
            FirstComeWinWriter writer,
            FirstComeProperties properties,
            String streamKey,
            String deadKey,
            String group,
            String consumerName,
            Duration deadAfter) {
        this.redis = redis;
        this.writer = writer;
        this.properties = properties;
        this.streamKey = streamKey;
        this.deadKey = deadKey;
        this.group = group;
        this.consumerName = consumerName;
        this.deadAfter = deadAfter;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (properties.enabled()) {
            try {
                ensureGroup();
                log.info("first come recorder ready consumer={}", consumerName);
            } catch (RuntimeException exception) {
                warn("group create", exception);
            }
        }
    }

    @Scheduled(
            fixedDelayString = "${snowthing.first-come.poll-delay-ms:1000}",
            initialDelayString = "${snowthing.first-come.poll-delay-ms:1000}")
    public void scheduledPoll() {
        if (!properties.enabled()) {
            return;
        }
        try {
            // 한 번에 batch-size만큼만 읽으므로, 꽉 찬 회차가 나오면 쉬지 않고 더 읽는다. 정원이 커도 기록이 초 단위로 밀리지 않게 한다.
            // 한 회차에 최대 MAX_ROUNDS_PER_TICK번까지만 돌아 스케줄러 스레드를 오래 잡지 않는다.
            int rounds = 0;
            while (poll() >= properties.batchSize() && ++rounds < MAX_ROUNDS_PER_TICK) {
                // 계속 읽는다
            }
        } catch (RuntimeException exception) {
            if (isNoGroup(exception)) {
                groupReady = false;
            }
            warn("poll", exception);
        }
    }

    /** 한 회차. 처리한 항목 수(격리 포함)를 돌려준다. 레디스 오류와 저장소 오류는 그대로 던진다. 저장소 오류가 나면 남은 항목은 다음 회차에 다시 본다. */
    public int poll() {
        if (!groupReady) {
            ensureGroup();
        }
        return reclaimStale() + readNew();
    }

    void ensureGroup() {
        try {
            redis.execute(
                    connection -> {
                        connection
                                .streamCommands()
                                .xGroupCreate(
                                        streamKey.getBytes(StandardCharsets.UTF_8),
                                        group,
                                        ReadOffset.from("0"),
                                        true);
                        return null;
                    },
                    true);
        } catch (RuntimeException exception) {
            if (!messageContains(exception, "BUSYGROUP")) {
                throw exception;
            }
        }
        groupReady = true;
    }

    private int reclaimStale() {
        StreamOperations<String, Object, Object> ops = redis.opsForStream();
        PendingMessages pending =
                ops.pending(
                        streamKey,
                        group,
                        Range.unbounded(),
                        properties.batchSize(),
                        properties.claimIdle());
        if (pending == null || pending.isEmpty()) {
            return 0;
        }
        Map<String, Long> deliveries = new HashMap<>();
        RecordId[] ids = new RecordId[pending.size()];
        int index = 0;
        for (PendingMessage message : pending) {
            deliveries.put(message.getIdAsString(), message.getTotalDeliveryCount());
            ids[index++] = message.getId();
        }
        List<MapRecord<String, Object, Object>> claimed =
                ops.claim(streamKey, group, consumerName, properties.claimIdle(), ids);
        if (claimed == null) {
            return 0;
        }
        int handled = 0;
        for (MapRecord<String, Object, Object> record : claimed) {
            long delivered = deliveries.getOrDefault(record.getId().getValue(), 0L);
            long ageMillis = System.currentTimeMillis() - record.getId().getTimestamp();
            if (delivered >= properties.maxDeliveries() && ageMillis >= deadAfter.toMillis()) {
                deadLetter(record, "max deliveries " + delivered);
                handled++;
            } else {
                handle(record);
                handled++;
            }
        }
        return handled;
    }

    private int readNew() {
        StreamOperations<String, Object, Object> ops = redis.opsForStream();
        @SuppressWarnings("unchecked")
        List<MapRecord<String, Object, Object>> records =
                ops.read(
                        Consumer.from(group, consumerName),
                        StreamReadOptions.empty().count(properties.batchSize()),
                        StreamOffset.create(streamKey, ReadOffset.lastConsumed()));
        if (records == null) {
            return 0;
        }
        int handled = 0;
        for (MapRecord<String, Object, Object> record : records) {
            handle(record);
            handled++;
        }
        return handled;
    }

    /** 항목 하나를 끝낸다. 저장소 오류는 ACK하지 않고 그대로 던져 이번 회차를 멈춘다. claimIdle 뒤에 다시 가져와 처리한다. */
    private void handle(MapRecord<String, Object, Object> record) {
        String id = record.getId().getValue();
        FirstComeWin win;
        try {
            win = FirstComeWin.parse(id, record.getValue());
        } catch (IllegalArgumentException exception) {
            deadLetter(record, "parse " + exception.getMessage());
            return;
        }
        FirstComeWinWriter.Result result = writer.write(win);
        if (result == FirstComeWinWriter.Result.CONFLICT) {
            deadLetter(record, "conflict");
        } else {
            done(record.getId());
        }
    }

    private void deadLetter(MapRecord<String, Object, Object> record, String reason) {
        Map<String, String> fields = new LinkedHashMap<>();
        record.getValue().forEach((k, v) -> fields.put(String.valueOf(k), String.valueOf(v)));
        fields.put("sourceId", record.getId().getValue());
        fields.put("reason", reason);
        redis.opsForStream().add(deadKey, fields);
        done(record.getId());
        log.warn("first come entry moved to dead stream id={} reason={}", record.getId(), reason);
    }

    private void done(RecordId id) {
        StreamOperations<String, Object, Object> ops = redis.opsForStream();
        ops.acknowledge(streamKey, group, id);
        ops.delete(streamKey, id);
    }

    private void warn(String action, RuntimeException exception) {
        long now = System.currentTimeMillis();
        long last = lastWarnAt.get();
        if (now - last >= WARN_INTERVAL_MILLIS && lastWarnAt.compareAndSet(last, now)) {
            log.warn(
                    "first come recorder {} failed type={} message={} suppressed={}",
                    action,
                    exception.getClass().getSimpleName(),
                    exception.getMessage(),
                    suppressedWarns.getAndSet(0));
        } else {
            suppressedWarns.incrementAndGet();
        }
    }

    private static boolean isNoGroup(Throwable exception) {
        return messageContains(exception, "NOGROUP");
    }

    private static boolean messageContains(Throwable exception, String text) {
        for (Throwable t = exception; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }

    private static String defaultConsumerName() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception exception) {
            host = "unknown";
        }
        return "first-come-" + host + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** 이 서버의 소비자 이름. 운영 확인용. */
    public String consumerName() {
        return consumerName;
    }

    Duration claimIdle() {
        return properties.claimIdle();
    }
}
