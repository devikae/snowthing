package com.ikae.snowthing.point.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.ikae.snowthing.point.account.LoginAccrual;
import com.ikae.snowthing.point.account.PointLedger;
import com.ikae.snowthing.point.consumer.PointConsumerMetrics.Outcome;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.Message;

/**
 * 메시지 종류에 따라 다른 적립으로 보내는지 본다 (IKA-232). SQS 대신 지우기 요청만 기록하는 가짜 클라이언트를 쓴다. 큐 왕복은
 * PointEventConsumerIntegrationTest(ElasticMQ)가 본다.
 */
@SpringBootTest
class PointEventConsumerRoutingTest {

    private static final long MEMBER_ID = 233L;

    @Autowired private PointLedger ledger;
    @Autowired private JdbcClient jdbc;

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql("DELETE FROM point_daily_accrual").update();
        jdbc.sql("DELETE FROM point_account").update();
    }

    @Test
    @DisplayName(
            "DAILY_LOGIN은 출석 적립으로, COMMENT_CREATED는 댓글 적립으로 가고, 둘 다 지운다. 같은 날 출석이 또 오면 DUPLICATE다")
    void routesByType() {
        List<Integer> deleted = new ArrayList<>();
        PointEventConsumer consumer =
                new PointEventConsumer(
                        fakeSqs(request -> deleted.add(request.entries().size())),
                        new PointConsumerProperties(true, "fake", "", null, 1, 10, null),
                        ledger,
                        new PointConsumerMetrics(new SimpleMeterRegistry()));
        OffsetDateTime at = OffsetDateTime.of(2026, 12, 15, 9, 0, 0, 0, ZoneOffset.ofHours(9));
        String login =
                "{\"version\":1,\"eventId\":\""
                        + LoginAccrual.eventIdFor(MEMBER_ID, at.toLocalDate())
                        + "\",\"type\":\"DAILY_LOGIN\",\"memberId\":"
                        + MEMBER_ID
                        + ",\"occurredAt\":\""
                        + at
                        + "\"}";
        String comment =
                "{\"version\":1,\"eventId\":\""
                        + UUID.randomUUID()
                        + "\",\"type\":\"COMMENT_CREATED\",\"memberId\":"
                        + MEMBER_ID
                        + ",\"commentId\":5,\"occurredAt\":\""
                        + at
                        + "\"}";

        List<Outcome> outcomes =
                consumer.processBatch(
                        List.of(message("1", login), message("2", comment), message("3", login)));

        assertThat(outcomes).containsExactly(Outcome.ACCRUED, Outcome.ACCRUED, Outcome.DUPLICATE);
        assertThat(deleted).containsExactly(3);
        assertThat(
                        jdbc.sql(
                                        "SELECT GROUP_CONCAT(reason ORDER BY reason) FROM point_history"
                                                + " WHERE member_id = ?")
                                .param(MEMBER_ID)
                                .query(String.class)
                                .single())
                .isEqualTo("COMMENT_CREATED,DAILY_LOGIN");
    }

    private static Message message(String id, String body) {
        return Message.builder().messageId(id).receiptHandle("r" + id).body(body).build();
    }

    private static SqsClient fakeSqs(Consumer<DeleteMessageBatchRequest> onDelete) {
        return (SqsClient)
                Proxy.newProxyInstance(
                        SqsClient.class.getClassLoader(),
                        new Class<?>[] {SqsClient.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("deleteMessageBatch")
                                    && args[0] instanceof Consumer<?> customizer) {
                                DeleteMessageBatchRequest.Builder builder =
                                        DeleteMessageBatchRequest.builder();
                                @SuppressWarnings("unchecked")
                                Consumer<DeleteMessageBatchRequest.Builder> typed =
                                        (Consumer<DeleteMessageBatchRequest.Builder>) customizer;
                                typed.accept(builder);
                                onDelete.accept(builder.build());
                                return DeleteMessageBatchResponse.builder().build();
                            }
                            if (method.getName().equals("close")) {
                                return null;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
    }
}
