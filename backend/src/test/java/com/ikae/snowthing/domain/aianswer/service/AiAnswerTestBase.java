package com.ikae.snowthing.domain.aianswer.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.message.entity.DirectMessage;
import com.ikae.snowthing.domain.message.repository.DirectMessageRepository;
import com.ikae.snowthing.domain.post.dto.PostCreateRequest;
import com.ikae.snowthing.domain.post.dto.PostUpdateRequest;
import com.ikae.snowthing.domain.post.entity.Post;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.entity.PostStatus;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.repository.PostRepository;
import com.ikae.snowthing.domain.post.service.PostService;
import com.ikae.snowthing.domain.search.service.SearchOutboxProcessor;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.testsupport.FakeLlmServer;
import com.ikae.snowthing.testsupport.SearchDocumentFullTextIndex;

/** AI 답변 통합 테스트의 공통 준비. 실제 MySQL과 Redis를 쓰고 LLM만 가짜 서버로 바꾼다. */
abstract class AiAnswerTestBase {

    protected static final FakeLlmServer PRIMARY = new FakeLlmServer();
    protected static final FakeLlmServer SECONDARY = new FakeLlmServer();

    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected TransactionTemplate transactions;
    @Autowired protected MemberRepository members;
    @Autowired protected PostCategoryRepository categories;
    @Autowired protected PostRepository posts;
    @Autowired protected PostService postService;
    @Autowired protected DirectMessageRepository messages;
    @Autowired protected SearchOutboxProcessor processor;
    @Autowired protected StringRedisTemplate redis;

    protected final List<Long> memberIds = new ArrayList<>();
    protected String categoryCode;
    protected Member writer;
    protected Member other;
    protected Member admin;
    private Long categoryId;

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) {
        // 테스트의 application.yml이 운영 파일을 가리므로 필요한 값을 모두 넣는다.
        provider(registry, "primary", PRIMARY, 300_000, 2_500_000);
        provider(registry, "secondary", SECONDARY, 300_000, 1_200_000);
    }

    private static void provider(
            DynamicPropertyRegistry registry,
            String name,
            FakeLlmServer server,
            long inputPrice,
            long outputPrice) {
        String prefix = "snowthing.ai-answer." + name + ".";
        registry.add(prefix + "base-url", server::baseUrl);
        registry.add(prefix + "model", () -> "fake-model");
        registry.add(prefix + "api-key", () -> "test-key");
        registry.add(prefix + "input-micro-usd-per-million", () -> inputPrice);
        registry.add(prefix + "output-micro-usd-per-million", () -> outputPrice);
    }

    @BeforeEach
    void setUpAnswerFixture() {
        SearchDocumentFullTextIndex.ensure(jdbc);
        clear();
        PRIMARY.reset();
        SECONDARY.reset();
        categoryCode =
                "AIA_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        transactions.executeWithoutResult(
                status -> {
                    writer = saveMember("w", Role.ROLE_USER);
                    other = saveMember("o", Role.ROLE_USER);
                    admin = saveMember("a", Role.ROLE_ADMIN);
                    categoryId =
                            categories
                                    .save(
                                            PostCategory.builder()
                                                    .code(categoryCode)
                                                    .name("AI 답변 테스트")
                                                    .build())
                                    .getId();
                });
    }

    @AfterEach
    void tearDownAnswerFixture() {
        clear();
        transactions.executeWithoutResult(
                status -> {
                    jdbc.update(
                            "DELETE FROM post_scrap WHERE post_id IN"
                                    + " (SELECT post_id FROM post WHERE category_id = ?)",
                            categoryId);
                    jdbc.update(
                            "DELETE FROM post_content_image_reference WHERE post_id IN"
                                    + " (SELECT post_id FROM post WHERE category_id = ?)",
                            categoryId);
                    jdbc.update("DELETE FROM post WHERE category_id = ?", categoryId);
                    jdbc.update("DELETE FROM post_category WHERE category_id = ?", categoryId);
                    for (Long id : memberIds) {
                        jdbc.update("DELETE FROM direct_message WHERE sender_id = ?", id);
                        jdbc.update("DELETE FROM notification WHERE receiver_id = ?", id);
                    }
                    for (Long id : memberIds) {
                        jdbc.update("DELETE FROM member WHERE member_id = ?", id);
                    }
                });
    }

    protected Member saveMember(String suffix, Role role) {
        String unique = UUID.randomUUID().toString();
        Member member =
                members.save(
                        Member.builder()
                                .publicId(UUID.randomUUID().toString())
                                .email(unique + "-" + suffix + "@test.invalid")
                                .nickname((suffix + unique).substring(0, 12))
                                .role(role)
                                .build());
        memberIds.add(member.getId());
        return member;
    }

    /** 글을 쓰고 색인까지 끝낸다. 공개 ID를 돌려준다. */
    protected String indexedPost(Member author, String title, String body) {
        String publicId = writePost(author, title, body);
        index();
        return publicId;
    }

    protected String writePost(Member author, String title, String body) {
        return postService
                .createPost(
                        new PostCreateRequest(categoryCode, title, body, false, null, List.of()),
                        details(author),
                        "127.0.0.1")
                .publicId();
    }

    protected void edit(Member author, String publicId, String title, String body) {
        postService.updatePost(
                publicId,
                new PostUpdateRequest(categoryCode, title, body, null, null),
                details(author));
    }

    protected void delete(Member author, String publicId) {
        postService.deletePost(publicId, null, details(author));
    }

    /** 색인은 그대로 두고 원문 상태만 바꾼다. */
    protected void hide(String publicId) {
        changeStatus(publicId, PostStatus.HIDDEN);
    }

    protected void changeStatus(String publicId, PostStatus postStatus) {
        transactions.executeWithoutResult(
                status -> {
                    Post post = posts.findByPublicId(publicId).orElseThrow();
                    post.changeStatus(postStatus);
                });
    }

    protected void scrap(Member member, String publicId) {
        jdbc.update(
                "INSERT INTO post_scrap (post_id, member_id, created_at)"
                        + " SELECT post_id, ?, NOW() FROM post WHERE public_id = ?",
                member.getId(),
                publicId);
    }

    protected void directMessage(Member sender, Member receiver, String content) {
        transactions.executeWithoutResult(
                status -> messages.save(new DirectMessage(sender, receiver, null, content)));
    }

    protected void index() {
        for (int i = 0; i < 50 && processor.processBatch() > 0; i++) {
            // 남은 이벤트가 없을 때까지
        }
    }

    protected static CustomUserDetails details(Member member) {
        return new CustomUserDetails(member);
    }

    private void clear() {
        jdbc.update("DELETE FROM search_outbox");
        jdbc.update("DELETE FROM search_index_state");
        jdbc.update("DELETE FROM search_document");
        // create-drop이라 회원 번호가 실행마다 다시 시작한다. 이전 실행의 한도 기록이 새 회원에게 붙지 않게 지운다.
        jdbc.update("DELETE FROM request_budget_window WHERE budget_key LIKE '%{ai-answer:%'");
        jdbc.update("DELETE FROM search_embedding");
        redis.delete(redis.keys("snowthing:ai-answer:*"));
        redis.delete(redis.keys("snowthing:query-embedding:*"));
    }
}
