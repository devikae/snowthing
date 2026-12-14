package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import com.ikae.snowthing.domain.point.config.PointRelayProperties;
import com.ikae.snowthing.domain.point.relay.DisabledPointEventSender;
import com.ikae.snowthing.domain.point.relay.PointEventSender;
import com.ikae.snowthing.domain.point.relay.SqsPointEventSender;
import com.ikae.snowthing.domain.point.repository.PointOutboxRepository;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;
import com.ikae.snowthing.domain.point.service.PointRelayProcessor;
import com.ikae.snowthing.testsupport.FakeSqsServer;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 포인트 릴레이 통합 테스트 (IKA-131). 실제 MySQL의 point_outbox에서 선점하고 결과를 기록한다.
 *
 * <ul>
 *   <li>정상 전송: 로컬 ElasticMQ(SNOWTHING_TEST_SQS_ENDPOINT, 기본 http://localhost:9324)에 테스트마다 새 큐를 만들어
 *       실제로 받은 본문까지 확인한다. 로컬은 {@code docker compose --profile msa up -d elasticmq}, CI는 서비스 컨테이너로
 *       띄운다
 *   <li>실패 주입: 연결 거부, 응답 유실, 500, 항목별 실패는 {@link FakeSqsServer}로 만든다(설계 D-5)
 * </ul>
 *
 * <p>처리기는 빈이 아니라 테스트마다 직접 만든다. 컨텍스트의 릴레이 플래그는 기본값(꺼짐)이다.
 */
@SpringBootTest
class PointRelayIntegrationTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AtomicLong NEXT_ID = new AtomicLong(System.nanoTime() % 1_000_000L);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PointOutboxRepository outbox;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private PointRelayProcessor contextProcessor;

    private FakeSqsServer fake;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM point_outbox");
        fake = new FakeSqsServer();
    }

    @AfterEach
    void tearDown() {
        fake.close();
        jdbc.update("DELETE FROM point_outbox");
    }

    @Test
    @DisplayName("기본 설정(릴레이 꺼짐)의 처리기는 꺼져 있고 PENDING 행을 건드리지 않는다")
    void disabledByDefault() {
        long id = insert(nowKst());

        assertThat(contextProcessor.enabled()).isFalse();
        assertThat(contextProcessor.processBatch()).isZero();
        assertThat(processor(new DisabledPointEventSender(), properties("", "")).processBatch())
                .isZero();

        Row row = row(id);
        assertThat(row.status()).isEqualTo("PENDING");
        assertThat(row.attempts()).isZero();
    }

    @Nested
    @DisplayName("ElasticMQ")
    class ElasticMq {

        private SqsClient admin;
        private String queueUrl;

        @BeforeEach
        void createQueue() {
            PointRelayProperties properties = properties(elasticMqEndpoint(), "");
            admin = SqsPointEventSender.createClient(properties);
            queueUrl =
                    admin.createQueue(
                                    request -> request.queueName("relay-test-" + UUID.randomUUID()))
                            .queueUrl();
        }

        @AfterEach
        void deleteQueue() {
            admin.deleteQueue(request -> request.queueUrl(queueUrl));
            admin.close();
        }

        @Test
        @DisplayName("PENDING 행을 보내면 SENT와 MessageId가 남고, 큐에는 설계 8장 형식의 본문이 들어간다")
        void sendsToQueue() {
            LocalDateTime occurredAt = nowKst().minusSeconds(3);
            long a = insert(occurredAt);
            long b = insert(occurredAt);
            long c = insert(occurredAt);
            PointRelayProperties properties = properties(elasticMqEndpoint(), queueUrl);
            PointRelayProcessor processor =
                    processor(
                            new SqsPointEventSender(
                                    SqsPointEventSender.createClient(properties), queueUrl),
                            properties);

            assertThat(processor.processBatch()).isEqualTo(3);
            assertThat(processor.processBatch()).isZero();

            for (long id : List.of(a, b, c)) {
                Row row = row(id);
                assertThat(row.status()).isEqualTo("SENT");
                assertThat(row.sqsMessageId()).isNotBlank();
                assertThat(row.attempts()).isEqualTo(1);
                assertThat(row.leaseUntil()).isNull();
                assertThat(row.lastErrorCode()).isNull();
            }
            List<Message> received =
                    admin.receiveMessage(
                                    request ->
                                            request.queueUrl(queueUrl)
                                                    .maxNumberOfMessages(10)
                                                    .waitTimeSeconds(1))
                            .messages();
            assertThat(received).hasSize(3);
            for (Message message : received) {
                JsonNode body = JSON.readTree(message.body());
                Row row = rowByEvent(body.get("eventId").asString());
                assertThat(body.get("version").asInt()).isEqualTo(1);
                assertThat(body.get("type").asString())
                        .isEqualTo(PointOutboxWriter.COMMENT_CREATED);
                assertThat(body.get("memberId").asLong()).isEqualTo(row.memberId());
                assertThat(body.get("commentId").asLong()).isEqualTo(row.commentId());
                String occurred = body.get("occurredAt").asString();
                assertThat(occurred).endsWith("+09:00");
                assertThat(OffsetDateTime.parse(occurred).toLocalDateTime())
                        .isEqualTo(row.occurredAt());
                assertThat(message.messageId()).isEqualTo(row.sqsMessageId());
                // 개인정보와 배치 내부 값은 본문에 없다.
                assertThat(body.propertyNames())
                        .containsExactlyInAnyOrder(
                                "version",
                                "eventId",
                                "type",
                                "memberId",
                                "commentId",
                                "occurredAt");
            }
        }
    }

    @Nested
    @DisplayName("실패 주입")
    class Failures {

        @Test
        @DisplayName("연결 거부: PENDING으로 돌아가고 due_at이 백오프만큼 밀리며 claim_token이 지워진다")
        void connectionRefused() {
            long id = insert(nowKst());
            String closed = "http://127.0.0.1:1";
            PointRelayProcessor processor = sqsProcessor(closed, closed + "/000000000000/q");

            LocalDateTime before = nowKst();
            assertThat(processor.processBatch()).isEqualTo(1);

            Row row = row(id);
            assertThat(row.status()).isEqualTo("PENDING");
            assertThat(row.attempts()).isEqualTo(1);
            assertThat(row.claimToken()).isNull();
            assertThat(row.leaseUntil()).isNull();
            assertThat(row.lastErrorCode()).isNotBlank();
            assertThat(row.dueAt()).isAfter(before.plus(Duration.ofMillis(2400)));
            assertThat(row.dueAt()).isBefore(nowKst().plusSeconds(6));
            // 아직 때가 되지 않아 다시 잡지 않는다.
            assertThat(processor.processBatch()).isZero();
        }

        @Test
        @DisplayName("받은 뒤 응답 유실(시간 초과): 쪽지 메일과 달리 다시 보내고, 큐에는 같은 eventId가 두 번 들어간다")
        void acceptedThenTimeoutIsResent() {
            long id = insert(nowKst());
            String eventId = row(id).eventId();
            fake.reset(FakeSqsServer.Mode.ACCEPT_THEN_HANG);
            fake.hang(Duration.ofSeconds(3));
            PointRelayProcessor processor = sqsProcessor(fake.endpoint(), fake.queueUrl());

            assertThat(processor.processBatch()).isEqualTo(1);
            Row afterTimeout = row(id);
            assertThat(afterTimeout.status()).isEqualTo("PENDING");
            assertThat(afterTimeout.lastErrorCode()).contains("Timeout");
            int acceptedWhileTimingOut = fake.acceptedMessages();
            assertThat(acceptedWhileTimingOut).isGreaterThanOrEqualTo(1);

            fake.reset(FakeSqsServer.Mode.ACCEPT);
            assertThat(processor.processBatch(nowKst().plusMinutes(10))).isEqualTo(1);

            Row sent = row(id);
            assertThat(sent.status()).isEqualTo("SENT");
            assertThat(sent.attempts()).isEqualTo(2);
            assertThat(fake.acceptedBodies()).hasSize(1).allMatch(body -> body.contains(eventId));
            // 첫 시도에서 받은 것과 합치면 같은 사건이 큐에 두 번 이상 들어갔다. 소비자 쪽 UNIQUE가 한 번만 적립한다.
            assertThat(acceptedWhileTimingOut + fake.acceptedMessages()).isGreaterThanOrEqualTo(2);
        }

        @Test
        @DisplayName("500 응답: SDK 기본 재시도가 켜져 있어 여러 번 부르고, 끝내 실패하면 PENDING으로 돌아간다")
        void serverErrorRetriedBySdkThenPending() {
            long id = insert(nowKst());
            fake.reset(FakeSqsServer.Mode.SERVER_ERROR);
            PointRelayProcessor processor = sqsProcessor(fake.endpoint(), fake.queueUrl());

            assertThat(processor.processBatch()).isEqualTo(1);

            assertThat(fake.requests()).isGreaterThanOrEqualTo(2);
            Row row = row(id);
            assertThat(row.status()).isEqualTo("PENDING");
            assertThat(row.lastErrorCode()).isEqualTo("SQS_InternalError");
        }

        @Test
        @DisplayName("일부 항목만 실패: 성공은 SENT, 재시도 가능은 PENDING, 발신자 잘못은 FAILED로 항목별 기록")
        void partialBatch() {
            long ok = insert(nowKst());
            long retry = insert(nowKst());
            long rejected = insert(nowKst());
            fake.reset(FakeSqsServer.Mode.ACCEPT);
            fake.failEntry(row(retry).eventId(), false, "InternalError");
            fake.failEntry(row(rejected).eventId(), true, "InvalidMessageContents");
            PointRelayProcessor processor = sqsProcessor(fake.endpoint(), fake.queueUrl());

            assertThat(processor.processBatch()).isEqualTo(3);

            assertThat(row(ok).status()).isEqualTo("SENT");
            assertThat(row(ok).sqsMessageId()).startsWith("fake-");
            assertThat(row(retry).status()).isEqualTo("PENDING");
            assertThat(row(retry).lastErrorCode()).isEqualTo("ENTRY_InternalError");
            assertThat(row(rejected).status()).isEqualTo("FAILED");
            assertThat(row(rejected).lastErrorCode()).isEqualTo("ENTRY_InvalidMessageContents");
            // FAILED는 다시 잡지 않는다.
            fake.reset(FakeSqsServer.Mode.ACCEPT);
            assertThat(processor.processBatch(nowKst().plusMinutes(10))).isEqualTo(1);
            assertThat(row(retry).status()).isEqualTo("SENT");
            assertThat(row(rejected).status()).isEqualTo("FAILED");
        }

        @Test
        @DisplayName("lease가 끝난 PROCESSING 행은 다시 보내고, 늦게 돌아온 옛 선점의 기록은 0행이다")
        void expiredLeaseIsResent() {
            long id = insert(nowKst());
            LocalDateTime past = nowKst().minusSeconds(5);
            jdbc.update(
                    "UPDATE point_outbox SET status = 'PROCESSING', claim_token = 'old-token',"
                            + " lease_until = ?, attempts = 1 WHERE outbox_id = ?",
                    past,
                    id);
            fake.reset(FakeSqsServer.Mode.ACCEPT);
            PointRelayProcessor processor = sqsProcessor(fake.endpoint(), fake.queueUrl());

            assertThat(processor.processBatch()).isEqualTo(1);

            Row row = row(id);
            assertThat(row.status()).isEqualTo("SENT");
            assertThat(row.attempts()).isEqualTo(2);
            assertThat(outbox.markSent(id, "old-token", "late", nowKst())).isZero();
            assertThat(row(id).sqsMessageId()).isEqualTo(row.sqsMessageId());
        }

        @Test
        @DisplayName("due_at이 아직 오지 않은 행은 잡지 않는다")
        void notDueYet() {
            long id = insert(nowKst());
            jdbc.update(
                    "UPDATE point_outbox SET due_at = ? WHERE outbox_id = ?",
                    nowKst().plusMinutes(1),
                    id);
            fake.reset(FakeSqsServer.Mode.ACCEPT);

            assertThat(sqsProcessor(fake.endpoint(), fake.queueUrl()).processBatch()).isZero();
            assertThat(fake.requests()).isZero();
        }
    }

    @Test
    @DisplayName("두 워커가 동시에 돌아도 SKIP LOCKED와 claim_token으로 같은 행을 두 번 보내지 않는다")
    void twoWorkersDoNotSendTheSameRow() throws Exception {
        Set<String> eventIds = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            eventIds.add(row(insert(nowKst())).eventId());
        }
        fake.reset(FakeSqsServer.Mode.ACCEPT);
        fake.acceptDelay(Duration.ofMillis(200));
        PointRelayProperties properties =
                new PointRelayProperties(
                        true,
                        fake.queueUrl(),
                        fake.endpoint(),
                        "ap-northeast-2",
                        5,
                        Duration.ofSeconds(30),
                        Duration.ofSeconds(5),
                        Duration.ofMinutes(5),
                        Duration.ofDays(7),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int worker = 0; worker < 2; worker++) {
                PointRelayProcessor processor =
                        processor(
                                new SqsPointEventSender(
                                        SqsPointEventSender.createClient(properties),
                                        fake.queueUrl()),
                                properties);
                futures.add(
                        pool.submit(
                                () -> {
                                    int total = 0;
                                    int sent;
                                    while ((sent = processor.processBatch()) > 0) {
                                        total += sent;
                                    }
                                    return total;
                                }));
            }
            int total = 0;
            for (Future<Integer> future : futures) {
                total += future.get(60, TimeUnit.SECONDS);
            }
            assertThat(total).isEqualTo(20);
        } finally {
            pool.shutdownNow();
        }

        List<String> sentEventIds =
                fake.acceptedBodies().stream()
                        .map(body -> JSON.readTree(body).get("eventId").asString())
                        .toList();
        assertThat(sentEventIds).hasSize(20).doesNotHaveDuplicates();
        assertThat(Set.copyOf(sentEventIds)).isEqualTo(eventIds);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM point_outbox WHERE status = 'SENT'",
                                Integer.class))
                .isEqualTo(20);
    }

    @Test
    @DisplayName("백오프는 기본 5초에서 두 배씩 늘고 5분에서 멈춘다(equal jitter)")
    void backoffBounds() {
        PointRelayProcessor processor =
                processor(new DisabledPointEventSender(), properties("", ""));
        for (int i = 0; i < 50; i++) {
            assertThat(backoff(processor, 1)).isBetween(2_500L, 5_000L);
            assertThat(backoff(processor, 3)).isBetween(10_000L, 20_000L);
            assertThat(backoff(processor, 30)).isBetween(150_000L, 300_000L);
        }
    }

    private static long backoff(PointRelayProcessor processor, int attempt) {
        try {
            var method = PointRelayProcessor.class.getDeclaredMethod("backoff", int.class);
            method.setAccessible(true);
            return ((Duration) method.invoke(processor, attempt)).toMillis();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private PointRelayProcessor sqsProcessor(String endpoint, String queueUrl) {
        PointRelayProperties properties = properties(endpoint, queueUrl);
        return processor(
                new SqsPointEventSender(SqsPointEventSender.createClient(properties), queueUrl),
                properties);
    }

    private PointRelayProcessor processor(
            PointEventSender sender, PointRelayProperties properties) {
        return new PointRelayProcessor(
                outbox, sender, properties, Clock.systemDefaultZone(), transactionManager);
    }

    /** 시험 속도를 위해 시도 제한 0.5초, 전체 2초로 줄인다. 나머지는 운영 기본값이다. */
    private static PointRelayProperties properties(String endpoint, String queueUrl) {
        return new PointRelayProperties(
                true,
                queueUrl,
                endpoint,
                "ap-northeast-2",
                10,
                Duration.ofSeconds(30),
                Duration.ofSeconds(5),
                Duration.ofMinutes(5),
                Duration.ofDays(7),
                Duration.ofMillis(500),
                Duration.ofSeconds(2));
    }

    private static String elasticMqEndpoint() {
        String value = System.getenv("SNOWTHING_TEST_SQS_ENDPOINT");
        return value == null || value.isBlank() ? "http://localhost:9324" : value.trim();
    }

    private static LocalDateTime nowKst() {
        return LocalDateTime.now(KST).truncatedTo(ChronoUnit.MICROS);
    }

    private long insert(LocalDateTime now) {
        long commentId = 900_000_000L + NEXT_ID.incrementAndGet();
        outbox.insertIfAbsent(
                PointOutboxWriter.commentCreatedEventId(commentId),
                PointOutboxWriter.COMMENT_CREATED,
                800_000_000L + commentId % 7,
                commentId,
                PointOutboxWriter.PAYLOAD_VERSION,
                now);
        return jdbc.queryForObject(
                "SELECT outbox_id FROM point_outbox WHERE comment_id = ?", Long.class, commentId);
    }

    private Row row(long id) {
        return jdbc.queryForObject(
                "SELECT * FROM point_outbox WHERE outbox_id = ?", (rs, n) -> map(rs), id);
    }

    private Row rowByEvent(String eventId) {
        return jdbc.queryForObject(
                "SELECT * FROM point_outbox WHERE event_id = ?", (rs, n) -> map(rs), eventId);
    }

    private static Row map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(
                rs.getString("event_id"),
                rs.getLong("member_id"),
                rs.getLong("comment_id"),
                rs.getObject("occurred_at", LocalDateTime.class),
                rs.getString("status"),
                rs.getInt("attempts"),
                rs.getObject("due_at", LocalDateTime.class),
                rs.getObject("lease_until", LocalDateTime.class),
                rs.getString("claim_token"),
                rs.getString("sqs_message_id"),
                rs.getString("last_error_code"));
    }

    private record Row(
            String eventId,
            long memberId,
            long commentId,
            LocalDateTime occurredAt,
            String status,
            int attempts,
            LocalDateTime dueAt,
            LocalDateTime leaseUntil,
            String claimToken,
            String sqsMessageId,
            String lastErrorCode) {}
}
