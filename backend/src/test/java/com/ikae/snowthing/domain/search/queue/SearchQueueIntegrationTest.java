package com.ikae.snowthing.domain.search.queue;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.post.dto.PostCreateRequest;
import com.ikae.snowthing.domain.post.dto.PostUpdateRequest;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.service.PostService;
import com.ikae.snowthing.domain.search.repository.SearchOutboxRepository;
import com.ikae.snowthing.domain.search.service.SearchEmbeddingIndexer;
import com.ikae.snowthing.domain.search.service.SearchOutboxProcessor;
import com.ikae.snowthing.domain.search.service.SearchOutboxScheduler;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.testsupport.FakeSqsServer;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/**
 * 색인 이벤트가 outbox에서 SQS를 거쳐 색인까지 가는 경로 (IKA-236). 실제 MySQL과 ElasticMQ를 쓴다.
 *
 * <p>워커 강제 종료는 "받았지만 처리 전", "커밋했지만 메시지를 지우기 전" 두 지점에서 멈춘 상태를 그대로 만들어 확인한다.
 */
@SpringBootTest
class SearchQueueIntegrationTest {

    private static final int VISIBILITY_SECONDS = 1;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MemberRepository members;
    @Autowired private PostCategoryRepository categories;
    @Autowired private PostService postService;
    @Autowired private SearchOutboxRepository outbox;
    @Autowired private SearchOutboxProcessor processor;
    @Autowired private SearchEmbeddingIndexer embeddingIndexer;

    private SearchQueueProperties properties;
    private SqsClient sqs;
    private String dlqUrl;
    private SearchQueueRelay relay;
    private SearchQueueConsumer consumer;
    private String categoryCode;
    private Long categoryId;
    private Member writer;
    private String publicId;

    @BeforeEach
    void setUp() {
        clearSearchTables();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        sqs = SearchQueueConfig.createClient(properties("unused"), Duration.ofSeconds(5));
        dlqUrl = sqs.createQueue(r -> r.queueName("search-dlq-" + suffix)).queueUrl();
        String dlqArn =
                sqs.getQueueAttributes(
                                r ->
                                        r.queueUrl(dlqUrl)
                                                .attributeNames(QueueAttributeName.QUEUE_ARN))
                        .attributes()
                        .get(QueueAttributeName.QUEUE_ARN);
        String queueUrl =
                sqs.createQueue(
                                r ->
                                        r.queueName("search-" + suffix)
                                                .attributes(
                                                        Map.of(
                                                                QueueAttributeName
                                                                        .VISIBILITY_TIMEOUT,
                                                                String.valueOf(VISIBILITY_SECONDS),
                                                                QueueAttributeName.REDRIVE_POLICY,
                                                                "{\"deadLetterTargetArn\":\""
                                                                        + dlqArn
                                                                        + "\",\"maxReceiveCount\":2}")))
                        .queueUrl();
        properties = properties(queueUrl);
        relay = relay(sqs, Clock.systemDefaultZone());
        consumer = new SearchQueueConsumer(sqs, properties, processor);

        categoryCode = "SQS_" + suffix.toUpperCase();
        transactions.executeWithoutResult(
                status -> {
                    writer =
                            members.save(
                                    Member.builder()
                                            .publicId(UUID.randomUUID().toString())
                                            .email(suffix + "@test.invalid")
                                            .nickname("q" + suffix)
                                            .role(Role.ROLE_USER)
                                            .build());
                    categoryId =
                            categories
                                    .save(
                                            PostCategory.builder()
                                                    .code(categoryCode)
                                                    .name("큐 테스트")
                                                    .build())
                                    .getId();
                });
        publicId =
                postService
                        .createPost(
                                new PostCreateRequest(
                                        categoryCode, "제목", "처음 본문", false, null, List.of()),
                                new CustomUserDetails(writer),
                                "127.0.0.1")
                        .publicId();
    }

    @AfterEach
    void tearDown() {
        clearSearchTables();
        sqs.deleteQueue(r -> r.queueUrl(properties.queueUrl()));
        sqs.deleteQueue(r -> r.queueUrl(dlqUrl));
        sqs.close();
        jdbc.update(
                "DELETE FROM post_content_image_reference WHERE post_id IN"
                        + " (SELECT post_id FROM post WHERE category_id = ?)",
                categoryId);
        jdbc.update("DELETE FROM post WHERE category_id = ?", categoryId);
        jdbc.update("DELETE FROM post_category WHERE category_id = ?", categoryId);
        jdbc.update("DELETE FROM member WHERE member_id = ?", writer.getId());
    }

    @Test
    @DisplayName("릴레이는 보내기만 하고, DONE은 소비자가 색인을 반영하면서 찍는다")
    void relayThenConsume() {
        assertThat(relay.relayBatch()).isEqualTo(1);
        assertThat(statuses()).containsExactly("PENDING");
        assertThat(indexed()).isEmpty();
        assertThat(relay.relayBatch()).as("보낸 이벤트를 바로 다시 보내지 않는다").isZero();

        receiveAll().forEach(consumer::handle);

        assertThat(statuses()).containsExactly("DONE");
        assertThat(indexed()).anyMatch(body -> body.contains("처음 본문"));
        assertThat(remaining()).isZero();
    }

    @Test
    @DisplayName("받은 뒤 처리 전에 죽으면 메시지가 다시 오고, 그 사이 수정된 최신 내용이 색인된다")
    void crashBeforeProcessing() throws Exception {
        relay.relayBatch();
        assertThat(receiveAll()).hasSize(1);
        // 여기서 워커가 죽었다. 그 사이 글이 수정된다.
        postService.updatePost(
                publicId,
                new PostUpdateRequest(categoryCode, "제목", "수정한 본문", null, null),
                new CustomUserDetails(writer));
        Thread.sleep(VISIBILITY_SECONDS * 1000L + 300);

        List<Message> redelivered = receiveAll();
        assertThat(redelivered).hasSize(1);
        redelivered.forEach(consumer::handle);

        assertThat(indexed())
                .anyMatch(body -> body.contains("수정한 본문"))
                .noneMatch(body -> body.contains("처음 본문"));
    }

    @Test
    @DisplayName("색인을 커밋하고 메시지를 지우기 전에 죽어도, 다시 온 메시지는 색인을 건드리지 않고 지워진다")
    void crashAfterCommitBeforeDelete() throws Exception {
        relay.relayBatch();
        Message message = receiveAll().getFirst();
        assertThat(processor.processDelivered(Long.parseLong(message.body()), 1)).isTrue();
        // 여기서 워커가 죽어 메시지를 지우지 못했다.
        LocalDateTime indexedAt = lastIndexedAt();
        Thread.sleep(VISIBILITY_SECONDS * 1000L + 300);

        List<Message> redelivered = receiveAll();
        assertThat(redelivered).hasSize(1);
        redelivered.forEach(consumer::handle);

        assertThat(lastIndexedAt()).isEqualTo(indexedAt);
        assertThat(statuses()).containsExactly("DONE");
        assertThat(remaining()).isZero();
    }

    @Test
    @DisplayName("큐에서 메시지가 사라져도 재전송 시간이 지나면 다시 보내 결국 반영한다")
    void lostMessageIsResent() {
        relay.relayBatch();
        receiveAll().forEach(consumer::delete);
        assertThat(statuses()).containsExactly("PENDING");

        Clock later = Clock.offset(Clock.systemDefaultZone(), Duration.ofMinutes(6));
        assertThat(relay(sqs, later).relayBatch()).isEqualTo(1);
        receiveAll().forEach(consumer::handle);

        assertThat(statuses()).containsExactly("DONE");
        assertThat(indexed()).isNotEmpty();
    }

    @Test
    @DisplayName("삭제 이벤트를 먼저 처리한 뒤 늦게 온 작성 이벤트가 글을 되살리지 않는다")
    void outOfOrderDeliveryDoesNotResurrect() {
        postService.deletePost(publicId, null, new CustomUserDetails(writer));
        relay.relayBatch();
        List<Message> received = receiveAll();
        assertThat(received).hasSize(2);

        received.stream()
                .sorted((a, b) -> Long.compare(Long.parseLong(b.body()), Long.parseLong(a.body())))
                .forEach(consumer::handle);

        assertThat(indexed()).isEmpty();
        assertThat(statuses()).containsOnly("DONE");
    }

    @Test
    @DisplayName("SQS가 실패하면 이벤트는 PENDING으로 남아 짧은 간격 뒤 다시 보낸다")
    void sendFailureKeepsEvent() {
        try (FakeSqsServer broken = new FakeSqsServer()) {
            broken.reset(FakeSqsServer.Mode.SERVER_ERROR);
            SearchQueueProperties toBroken =
                    new SearchQueueProperties(
                            broken.queueUrl(), broken.endpoint(), null, 1, null, null, null);
            try (SqsClient client =
                    SearchQueueConfig.createClient(toBroken, Duration.ofSeconds(5))) {
                SearchQueueRelay failing =
                        new SearchQueueRelay(
                                client,
                                toBroken,
                                outbox,
                                Clock.systemDefaultZone(),
                                transactionManager);
                assertThat(failing.relayBatch()).isZero();
            }
        }
        assertThat(statuses()).containsExactly("PENDING");
        assertThat(jdbc.queryForObject("SELECT last_error_code FROM search_outbox", String.class))
                .isEqualTo("SQS_SEND");

        Clock later = Clock.offset(Clock.systemDefaultZone(), Duration.ofSeconds(10));
        assertThat(relay(sqs, later).relayBatch()).isEqualTo(1);
    }

    @Test
    @DisplayName("형식이 깨진 메시지는 DLQ로 가고 뒤의 정상 메시지를 막지 않는다")
    void malformedMessageGoesToDlq() throws Exception {
        sqs.sendMessage(r -> r.queueUrl(properties.queueUrl()).messageBody("not-a-number"));
        relay.relayBatch();
        for (int i = 0; i < 4; i++) {
            receiveAll().forEach(consumer::handle);
            Thread.sleep(VISIBILITY_SECONDS * 1000L + 200);
        }

        assertThat(statuses()).containsExactly("DONE");
        assertThat(sqs.receiveMessage(r -> r.queueUrl(dlqUrl).waitTimeSeconds(2)).messages())
                .extracting(Message::body)
                .containsExactly("not-a-number");
    }

    @Test
    @DisplayName("소비자를 켜면 스스로 받아 처리하고, 끄면 롱 폴링 중이어도 바로 멈춘다")
    void lifecycle() throws Exception {
        SearchQueueConsumer running =
                new SearchQueueConsumer(
                        SearchQueueConfig.createClient(properties, Duration.ofSeconds(25)),
                        properties,
                        processor);
        running.start();
        try {
            relay.relayBatch();
            for (int i = 0; i < 50 && !statuses().equals(List.of("DONE")); i++) {
                Thread.sleep(100);
            }
            assertThat(statuses()).containsExactly("DONE");

            long startedAt = System.nanoTime();
            running.stop();
            assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
                    .isLessThan(Duration.ofSeconds(5));
        } finally {
            running.stop();
        }
    }

    @Test
    @DisplayName("기본값 db에서는 큐 빈이 없고, sqs면 기존 폴링 처리기가 빠진다")
    void transportSelectsOnePath() {
        ApplicationContextRunner runner =
                new ApplicationContextRunner()
                        .withBean(SearchOutboxRepository.class, () -> outbox)
                        .withBean(SearchOutboxProcessor.class, () -> processor)
                        .withBean(SearchEmbeddingIndexer.class, () -> embeddingIndexer)
                        .withBean(Clock.class, Clock::systemDefaultZone)
                        .withBean(PlatformTransactionManager.class, () -> transactionManager)
                        .withUserConfiguration(
                                SearchQueueConfig.class, SearchOutboxScheduler.class);

        runner.run(
                context ->
                        assertThat(context)
                                .hasSingleBean(SearchOutboxScheduler.class)
                                .doesNotHaveBean(SearchQueueRelay.class)
                                .doesNotHaveBean(SearchQueueConsumer.class));
        runner.withPropertyValues(
                        "snowthing.search.indexer.transport=sqs",
                        "snowthing.search.queue.queue-url=" + properties.queueUrl(),
                        "snowthing.search.queue.sqs-endpoint=" + endpoint())
                .run(
                        context ->
                                assertThat(context)
                                        .doesNotHaveBean(SearchOutboxScheduler.class)
                                        .hasSingleBean(SearchQueueRelay.class)
                                        .hasSingleBean(SearchQueueConsumer.class)
                                        .hasSingleBean(SearchEmbeddingRefresher.class));
        runner.withPropertyValues(
                        "snowthing.search.indexer.transport=sqs",
                        "snowthing.search.indexer.enabled=false")
                .run(
                        context ->
                                assertThat(context)
                                        .hasNotFailed()
                                        .doesNotHaveBean(SearchQueueRelay.class)
                                        .doesNotHaveBean(SearchQueueConsumer.class));
        runner.withPropertyValues("snowthing.search.indexer.transport=sqs")
                .run(context -> assertThat(context).hasFailed());
    }

    private SearchQueueRelay relay(SqsClient client, Clock clock) {
        return new SearchQueueRelay(client, properties, outbox, clock, transactionManager);
    }

    private static SearchQueueProperties properties(String queueUrl) {
        return new SearchQueueProperties(queueUrl, endpoint(), null, 1, null, null, null);
    }

    private static String endpoint() {
        String value = System.getenv("SNOWTHING_TEST_SQS_ENDPOINT");
        return value == null || value.isBlank() ? "http://localhost:9324" : value;
    }

    private List<Message> receiveAll() {
        return consumer.receive(1);
    }

    /** 큐에 남은 메시지 수. 받았지만 아직 지우지 않은 것도 센다. */
    private int remaining() {
        return sqs
                .getQueueAttributes(
                        r ->
                                r.queueUrl(properties.queueUrl())
                                        .attributeNames(
                                                QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES,
                                                QueueAttributeName
                                                        .APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE))
                .attributes()
                .values()
                .stream()
                .mapToInt(Integer::parseInt)
                .sum();
    }

    private List<String> statuses() {
        return jdbc.queryForList(
                "SELECT status FROM search_outbox ORDER BY event_id", String.class);
    }

    private List<String> indexed() {
        return jdbc.queryForList(
                "SELECT body FROM search_document WHERE category_code = ?",
                String.class,
                categoryCode);
    }

    private LocalDateTime lastIndexedAt() {
        return jdbc.queryForObject(
                "SELECT MAX(indexed_at) FROM search_document WHERE category_code = ?",
                LocalDateTime.class,
                categoryCode);
    }

    private void clearSearchTables() {
        jdbc.update("DELETE FROM search_outbox");
        jdbc.update("DELETE FROM search_index_state");
        jdbc.update("DELETE FROM search_document");
    }
}
