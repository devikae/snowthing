package com.ikae.snowthing.point.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ikae.snowthing.point.account.AccrualOutcome;
import com.ikae.snowthing.point.account.CommentAccrual;
import com.ikae.snowthing.point.account.PointLedger;
import com.ikae.snowthing.point.consumer.PointConsumerMetrics.Outcome;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/**
 * 소비자 통합 테스트 (IKA-131). 실제 MySQL 시험 스키마와 로컬 ElasticMQ(SNOWTHING_POINT_TEST_SQS_ENDPOINT, 기본
 * http://localhost:9324)에서 돈다. 로컬은 {@code docker compose --profile msa up -d elasticmq}, CI는 서비스
 * 컨테이너다.
 *
 * <p>가시성 제한과 DLQ 이동은 큐 자체의 동작이라 가짜 서버가 아니라 SQS 호환 서버로 확인한다(설계 D-5). 테스트마다 가시성 제한 1초,
 * maxReceiveCount 5인 새 큐와 DLQ를 만든다. 소비자는 빈이 아니라 테스트마다 직접 만들고, 롱 폴링은 1초로 줄인다.
 */
@SpringBootTest
class PointEventConsumerIntegrationTest {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final long MEMBER_ID = 31L;

    @Autowired private PointLedger ledger;
    @Autowired private JdbcClient jdbc;
    @Autowired private PointEventConsumer contextConsumer;

    private SqsClient sqs;
    private String queueUrl;
    private String dlqUrl;
    private PointEventConsumer consumer;
    private PointConsumerMetrics metrics;

    @BeforeEach
    void setUp() {
        clearTables();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        sqs = PointConsumerConfig.createClient(properties("", 1));
        dlqUrl = sqs.createQueue(r -> r.queueName("consumer-test-dlq-" + suffix)).queueUrl();
        String dlqArn =
                sqs.getQueueAttributes(
                                r ->
                                        r.queueUrl(dlqUrl)
                                                .attributeNames(QueueAttributeName.QUEUE_ARN))
                        .attributes()
                        .get(QueueAttributeName.QUEUE_ARN);
        queueUrl =
                sqs.createQueue(
                                r ->
                                        r.queueName("consumer-test-" + suffix)
                                                .attributes(
                                                        Map.of(
                                                                QueueAttributeName
                                                                        .VISIBILITY_TIMEOUT,
                                                                "1",
                                                                QueueAttributeName.REDRIVE_POLICY,
                                                                "{\"maxReceiveCount\":\"5\","
                                                                        + "\"deadLetterTargetArn\":\""
                                                                        + dlqArn
                                                                        + "\"}")))
                        .queueUrl();
        metrics = new PointConsumerMetrics(new SimpleMeterRegistry());
    }

    @AfterEach
    void tearDown() {
        if (consumer != null) {
            consumer.stop();
        }
        sqs.deleteQueue(r -> r.queueUrl(queueUrl));
        sqs.deleteQueue(r -> r.queueUrl(dlqUrl));
        sqs.close();
        clearTables();
    }

    @Test
    @DisplayName("기본 설정(소비자 꺼짐)에서는 소비자 빈이 시작되지 않는다")
    void disabledByDefault() {
        assertThat(contextConsumer.isAutoStartup()).isFalse();
        assertThat(contextConsumer.isRunning()).isFalse();
    }

    @Test
    @DisplayName("정상 메시지: 적립을 커밋한 뒤 지워서 큐가 빈다")
    void accruesAndDeletes() {
        String eventId = UUID.randomUUID().toString();
        send(body(eventId, 1));

        startConsumer(ledger, 1);
        await(() -> balance() == 10 && queueEmpty(queueUrl));

        assertThat(historyCount()).isEqualTo(1);
        assertThat(metrics.count(Outcome.ACCRUED)).isEqualTo(1);
        assertThat(metrics.count(Outcome.DUPLICATE)).isZero();
    }

    @Test
    @DisplayName("같은 eventId 메시지가 두 번 들어와도 잔액은 10점만 오르고 둘 다 지운다")
    void sameMessageTwiceAccruesOnce() {
        String eventId = UUID.randomUUID().toString();
        send(body(eventId, 1));
        send(body(eventId, 1));

        startConsumer(ledger, 1);
        await(
                () ->
                        metrics.count(Outcome.ACCRUED) + metrics.count(Outcome.DUPLICATE) == 2
                                && queueEmpty(queueUrl));

        assertThat(balance()).isEqualTo(10);
        assertThat(historyCount()).isEqualTo(1);
        assertThat(metrics.count(Outcome.ACCRUED)).isEqualTo(1);
        assertThat(metrics.count(Outcome.DUPLICATE)).isEqualTo(1);
    }

    @Test
    @DisplayName("적립 커밋 뒤 지우기 전에 죽은 경우: 가시성 제한 뒤 다시 받아 DUPLICATE로 끝내고 지운다")
    void redeliveryAfterCommitBeforeDelete() {
        String eventId = UUID.randomUUID().toString();
        send(body(eventId, 1));
        // 죽은 소비자 흉내: 받아서 적립까지 커밋하고 지우지 않는다.
        List<Message> first =
                sqs.receiveMessage(r -> r.queueUrl(queueUrl).waitTimeSeconds(1)).messages();
        assertThat(first).hasSize(1);
        assertThat(ledger.accrueComment(PointEventParser.parse(first.get(0).body())))
                .isEqualTo(AccrualOutcome.ACCRUED);

        startConsumer(ledger, 1);
        await(() -> metrics.count(Outcome.DUPLICATE) == 1 && queueEmpty(queueUrl));

        assertThat(balance()).isEqualTo(10);
        assertThat(historyCount()).isEqualTo(1);
        assertThat(metrics.count(Outcome.ACCRUED)).isZero();
    }

    @Test
    @DisplayName("처리 불가 메시지(version 99)는 지우지 않아 5번 받은 뒤 DLQ로 가고, 섞인 정상 메시지 5개는 적립된다")
    void unprocessableGoesToDlq() {
        String bad = UUID.randomUUID().toString();
        send(body(bad, 99));
        for (int i = 0; i < 5; i++) {
            send(body(UUID.randomUUID().toString(), 1));
        }

        startConsumer(ledger, 1);
        await(() -> approximateMessages(dlqUrl) == 1 && queueEmpty(queueUrl));

        assertThat(balance()).isEqualTo(50);
        assertThat(historyCount()).isEqualTo(5);
        assertThat(metrics.count(Outcome.ACCRUED)).isEqualTo(5);
        assertThat(metrics.count(Outcome.UNPROCESSABLE)).isEqualTo(5);
        List<Message> dead =
                sqs.receiveMessage(r -> r.queueUrl(dlqUrl).waitTimeSeconds(1)).messages();
        assertThat(dead).hasSize(1);
        assertThat(dead.get(0).body()).contains(bad).contains("\"version\":99");
    }

    @Test
    @DisplayName("적립 중 예외(DB 장애 흉내)면 지우지 않는다. 다시 받다가 5번 뒤 DLQ로 가고 잔액은 그대로다")
    void ledgerFailureKeepsMessage() {
        send(body(UUID.randomUUID().toString(), 1));
        PointLedger failing =
                new PointLedger(jdbc) {
                    @Override
                    public AccrualOutcome accrueComment(CommentAccrual request) {
                        throw new IllegalStateException("db down");
                    }
                };

        startConsumer(failing, 1);
        await(() -> approximateMessages(dlqUrl) == 1 && queueEmpty(queueUrl));

        assertThat(metrics.count(Outcome.FAILED)).isEqualTo(5);
        assertThat(balance()).isZero();
    }

    @Test
    @DisplayName("종료: 롱 폴링(20초) 대기 중이어도 깨워서 바로 멈춘다")
    void stopsDuringLongPoll() throws InterruptedException {
        startConsumer(ledger, 20);
        Thread.sleep(1_000);

        long started = System.nanoTime();
        consumer.stop();
        Duration took = Duration.ofNanos(System.nanoTime() - started);

        assertThat(consumer.isRunning()).isFalse();
        assertThat(took).isLessThan(Duration.ofSeconds(5));
        System.out.printf("point consumer stop during long poll took %d ms%n", took.toMillis());
    }

    private void startConsumer(PointLedger target, int waitTimeSeconds) {
        PointConsumerProperties properties = properties(queueUrl, waitTimeSeconds);
        consumer =
                new PointEventConsumer(
                        PointConsumerConfig.createClient(properties), properties, target, metrics);
        consumer.start();
    }

    private static PointConsumerProperties properties(String queue, int waitTimeSeconds) {
        return new PointConsumerProperties(
                true,
                queue,
                elasticMqEndpoint(),
                "ap-northeast-2",
                waitTimeSeconds,
                10,
                Duration.ofSeconds(15));
    }

    private static String elasticMqEndpoint() {
        String value = System.getenv("SNOWTHING_POINT_TEST_SQS_ENDPOINT");
        return value == null || value.isBlank() ? "http://localhost:9324" : value.trim();
    }

    private static String body(String eventId, int version) {
        return "{\"version\":"
                + version
                + ",\"eventId\":\""
                + eventId
                + "\",\"type\":\"COMMENT_CREATED\",\"memberId\":"
                + MEMBER_ID
                + ",\"commentId\":"
                + Math.abs(eventId.hashCode() % 100_000 + 1)
                + ",\"occurredAt\":\""
                + OffsetDateTime.now(KST)
                + "\"}";
    }

    private void send(String body) {
        sqs.sendMessage(r -> r.queueUrl(queueUrl).messageBody(body));
    }

    private boolean queueEmpty(String url) {
        Map<QueueAttributeName, String> attributes =
                sqs.getQueueAttributes(
                                r ->
                                        r.queueUrl(url)
                                                .attributeNames(
                                                        QueueAttributeName
                                                                .APPROXIMATE_NUMBER_OF_MESSAGES,
                                                        QueueAttributeName
                                                                .APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE))
                        .attributes();
        return "0".equals(attributes.get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES))
                && "0"
                        .equals(
                                attributes.get(
                                        QueueAttributeName
                                                .APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE));
    }

    private int approximateMessages(String url) {
        return Integer.parseInt(
                sqs.getQueueAttributes(
                                r ->
                                        r.queueUrl(url)
                                                .attributeNames(
                                                        QueueAttributeName
                                                                .APPROXIMATE_NUMBER_OF_MESSAGES))
                        .attributes()
                        .get(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES));
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("condition not met in 30 seconds");
    }

    private long balance() {
        return jdbc.sql("SELECT COALESCE(SUM(balance), 0) FROM point_account WHERE member_id = ?")
                .param(MEMBER_ID)
                .query(Long.class)
                .single();
    }

    private long historyCount() {
        return jdbc.sql("SELECT COUNT(*) FROM point_history WHERE member_id = ?")
                .param(MEMBER_ID)
                .query(Long.class)
                .single();
    }

    private void clearTables() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql("DELETE FROM point_daily_accrual").update();
        jdbc.sql("DELETE FROM point_account").update();
    }
}
