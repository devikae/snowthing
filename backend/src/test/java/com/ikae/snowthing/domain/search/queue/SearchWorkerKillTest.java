package com.ikae.snowthing.domain.search.queue;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.SnowthingApplication;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.post.dto.PostCreateRequest;
import com.ikae.snowthing.domain.post.dto.PostUpdateRequest;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.service.PostService;
import com.ikae.snowthing.domain.search.service.SearchOutboxProcessor;
import com.ikae.snowthing.global.security.CustomUserDetails;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/**
 * 색인 워커를 실제 별도 프로세스로 띄우고 처리 도중에 강제로 죽인다 (IKA-236). 결과는 build/ai-worker-kill.md.
 *
 * <p>죽는 시점을 정하려고 이 테스트가 색인 상태 행을 잠가 둔다. 워커는 메시지를 받고 트랜잭션을 연 채 그 행을 기다리고, 그때 프로세스를 죽인다. 운영 코드에는 시험용
 * 장치를 넣지 않는다.
 */
@SpringBootTest
class SearchWorkerKillTest {

    private static final int VISIBILITY_SECONDS = 15;
    private static final Duration START_LIMIT = Duration.ofSeconds(120);

    @TempDir Path work;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private TransactionTemplate transactions;
    @Autowired private MemberRepository members;
    @Autowired private PostCategoryRepository categories;
    @Autowired private PostService postService;
    @Autowired private SearchOutboxProcessor processor;

    private SqsClient sqs;
    private String queueUrl;
    private String categoryCode;
    private Member writer;
    private Process worker;

    @BeforeEach
    void setUp() {
        clearSearchTables();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        sqs =
                SearchQueueConfig.createClient(
                        new SearchQueueProperties("unused", endpoint(), null, 1, null, null, null),
                        Duration.ofSeconds(5));
        queueUrl =
                sqs.createQueue(
                                r ->
                                        r.queueName("search-kill-" + suffix)
                                                .attributes(
                                                        Map.of(
                                                                QueueAttributeName
                                                                        .VISIBILITY_TIMEOUT,
                                                                String.valueOf(
                                                                        VISIBILITY_SECONDS))))
                        .queueUrl();
        categoryCode = "KILL_" + suffix.toUpperCase();
        transactions.executeWithoutResult(
                status -> {
                    writer =
                            members.save(
                                    Member.builder()
                                            .publicId(UUID.randomUUID().toString())
                                            .email(suffix + "@test.invalid")
                                            .nickname("k" + suffix)
                                            .role(Role.ROLE_USER)
                                            .build());
                    categories.save(
                            PostCategory.builder().code(categoryCode).name("워커 종료 시험").build());
                });
    }

    @AfterEach
    void tearDown() {
        if (worker != null) {
            worker.destroyForcibly();
        }
        sqs.deleteQueue(r -> r.queueUrl(queueUrl));
        sqs.close();
        clearSearchTables();
        String posts =
                "(SELECT post_id FROM post WHERE category_id ="
                        + " (SELECT category_id FROM post_category WHERE code = ?))";
        jdbc.update(
                "DELETE FROM post_content_image_reference WHERE post_id IN " + posts, categoryCode);
        jdbc.update(
                "DELETE FROM post WHERE category_id ="
                        + " (SELECT category_id FROM post_category WHERE code = ?)",
                categoryCode);
        jdbc.update("DELETE FROM post_category WHERE code = ?", categoryCode);
        jdbc.update("DELETE FROM member WHERE member_id = ?", writer.getId());
    }

    @Test
    @DisplayName("글을 고치고 지운 직후 워커를 강제로 죽여도, 다시 띄우면 최신 내용만 남고 지운 글은 사라진다")
    void killedWorkerRecovers() throws Exception {
        String edited = write("고칠 글", "처음 본문");
        String deleted = write("지울 글", "지울 본문");
        while (processor.processBatch() > 0) {
            // 처음 상태를 색인한다.
        }
        List<String> before = indexed();
        assertThat(before).anyMatch(b -> b.contains("처음 본문")).anyMatch(b -> b.contains("지울 본문"));

        postService.updatePost(
                edited,
                new PostUpdateRequest(categoryCode, "고칠 글", "수정한 본문", null, null),
                new CustomUserDetails(writer));
        postService.deletePost(deleted, null, new CustomUserDetails(writer));

        try (Connection lock = dataSource.getConnection()) {
            lock.setAutoCommit(false);
            try (PreparedStatement select =
                    lock.prepareStatement("SELECT source_id FROM search_index_state FOR UPDATE")) {
                select.executeQuery();
            }
            worker = startWorker("first");
            waitUntil(() -> inFlight() == 2, "워커가 메시지를 받음");
            worker.destroyForcibly();
            assertThat(worker.waitFor(20, TimeUnit.SECONDS)).isTrue();
            assertThat(worker.exitValue()).as("정상 종료가 아님").isNotZero();
            lock.rollback();
        }
        assertThat(pending()).as("처리하던 이벤트는 끝난 것으로 표시되지 않는다").isEqualTo(2);
        assertThat(indexed()).as("반쯤 반영된 것도 없다").containsExactlyInAnyOrderElementsOf(before);

        long restartedAt = System.nanoTime();
        worker = startWorker("second");
        waitUntil(() -> pending() == 0, "다시 띄운 워커가 모두 처리함");
        long recoveredMillis = (System.nanoTime() - restartedAt) / 1_000_000;

        assertThat(indexed())
                .anyMatch(b -> b.contains("수정한 본문"))
                .noneMatch(b -> b.contains("처음 본문"))
                .noneMatch(b -> b.contains("지울 본문"));
        waitUntil(() -> inFlight() + visible() == 0, "처리한 메시지가 큐에서 지워짐");
        Files.writeString(
                Path.of("build", "ai-worker-kill.md"),
                "# 워커 강제 종료 시험\n\n- 처리 중이던 이벤트: 2건, 종료 뒤 유실: 0건\n"
                        + "- 다시 띄운 뒤 모두 반영될 때까지: "
                        + recoveredMillis
                        + "ms (앱 시작 시간과 가시성 제한 "
                        + VISIBILITY_SECONDS
                        + "초 포함)\n");
    }

    private String write(String title, String body) {
        return postService
                .createPost(
                        new PostCreateRequest(categoryCode, title, body, false, null, List.of()),
                        new CustomUserDetails(writer),
                        "127.0.0.1")
                .publicId();
    }

    private Process startWorker(String name) throws IOException {
        // 클래스 경로가 윈도우 명령줄 길이를 넘으므로 인자 파일로 넘긴다.
        Path arguments = work.resolve(name + ".args");
        Files.writeString(
                arguments,
                "-cp \"" + System.getProperty("java.class.path").replace("\\", "\\\\") + "\"");
        return new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Xmx512m",
                        "@" + arguments,
                        SnowthingApplication.class.getName(),
                        "--spring.profiles.active=test",
                        "--server.port=0",
                        "--spring.jpa.hibernate.ddl-auto=none",
                        "--spring.sql.init.mode=never",
                        "--spring.datasource.hikari.maximum-pool-size=4",
                        "--snowthing.search.indexer.enabled=true",
                        "--snowthing.search.indexer.transport=sqs",
                        "--snowthing.search.indexer.initial-delay-ms=0",
                        "--snowthing.search.queue.queue-url=" + queueUrl,
                        "--snowthing.search.queue.sqs-endpoint=" + endpoint())
                .redirectErrorStream(true)
                .redirectOutput(Path.of("build", "worker-" + name + ".log").toFile())
                .start();
    }

    private void waitUntil(BooleanSupplier condition, String what) throws InterruptedException {
        long deadline = System.nanoTime() + START_LIMIT.toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(worker.isAlive()).as("워커가 살아 있어야 한다: " + what).isTrue();
            assertThat(System.nanoTime()).as("시간 초과: " + what).isLessThan(deadline);
            Thread.sleep(100);
        }
    }

    private static String endpoint() {
        String value = System.getenv("SNOWTHING_TEST_SQS_ENDPOINT");
        return value == null || value.isBlank() ? "http://localhost:9324" : value;
    }

    private int inFlight() {
        return count(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE);
    }

    private int visible() {
        return count(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES);
    }

    private int count(QueueAttributeName name) {
        return Integer.parseInt(
                sqs.getQueueAttributes(r -> r.queueUrl(queueUrl).attributeNames(name))
                        .attributes()
                        .get(name));
    }

    private int pending() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM search_outbox WHERE status <> 'DONE'", Integer.class);
    }

    private List<String> indexed() {
        return jdbc.queryForList(
                "SELECT body FROM search_document WHERE category_code = ? AND body LIKE '%본문%'",
                String.class, categoryCode);
    }

    private void clearSearchTables() {
        jdbc.update("DELETE FROM search_outbox");
        jdbc.update("DELETE FROM search_index_state");
        jdbc.update("DELETE FROM search_document");
    }
}
