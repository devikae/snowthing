package com.ikae.snowthing.domain.push.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.comment.dto.CommentCreateRequest;
import com.ikae.snowthing.domain.comment.service.CommentService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberWithdrawalRepository;
import com.ikae.snowthing.domain.message.dto.DirectMessageSendRequest;
import com.ikae.snowthing.domain.message.service.DirectMessageService;
import com.ikae.snowthing.domain.post.dto.PostCreateRequest;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.service.PostService;
import com.ikae.snowthing.global.security.CustomUserDetails;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 앱 기기 등록 API, 댓글과 쪽지 뒤 Expo 발송, DeviceNotRegistered 토큰 정리를 실제 MySQL과 커밋으로 본다. Expo로 나가는 HTTP만
 * 대체한다.
 *
 * <p>AFTER_COMMIT 리스너는 테스트 트랜잭션 안에서는 불리지 않으므로 클래스에 {@code @Transactional}을 두지 않고 직접 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AppPushIntegrationTest {

    private static final String IP = "127.0.0.1";
    private static final URI SEND = URI.create("https://exp.test/send");
    private static final URI RECEIPTS = URI.create("https://exp.test/receipts");
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);

    @DynamicPropertySource
    static void appPush(DynamicPropertyRegistry registry) {
        registry.add("snowthing.app-push.enabled", () -> "true");
        registry.add("snowthing.app-push.send-url", SEND::toString);
        registry.add("snowthing.app-push.receipts-url", RECEIPTS::toString);
        registry.add("snowthing.app-push.retry-backoff", () -> "1ms");
        registry.add("snowthing.app-push.receipt-delay", () -> "200ms");
    }

    @MockitoBean private ExpoPushClient expoPushClient;

    @Autowired private MockMvc mockMvc;
    @Autowired private AppPushListener appPushListener;
    @Autowired private PostService postService;
    @Autowired private CommentService commentService;
    @Autowired private DirectMessageService directMessageService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberWithdrawalRepository withdrawalRepository;
    @Autowired private PostCategoryRepository categoryRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;

    private final List<Long> memberIds = new ArrayList<>();
    private final List<String> postIds = new ArrayList<>();

    private CustomUserDetails author;
    private CustomUserDetails commenter;

    @BeforeEach
    void setUp() {
        categoryRepository
                .findByCode("FREE")
                .orElseGet(() -> categoryRepository.save(new PostCategory("자유게시판", "FREE")));
        author = new CustomUserDetails(saveMember("앱푸시글쓴이"));
        commenter = new CustomUserDetails(saveMember("앱푸시댓글러"));
    }

    @AfterEach
    void tearDown() {
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM app_push_device WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM notification WHERE receiver_id = ?", memberId);
            jdbc.update("DELETE FROM dm_mail_outbox WHERE recipient_member_id = ?", memberId);
            jdbc.update(
                    "DELETE FROM direct_message WHERE sender_id = ? OR receiver_id = ?",
                    memberId,
                    memberId);
        }
        for (String publicId : postIds) {
            Long postId =
                    jdbc.queryForObject(
                            "SELECT post_id FROM post WHERE public_id = ?", Long.class, publicId);
            jdbc.update("DELETE FROM comment WHERE post_id = ?", postId);
            jdbc.update("DELETE FROM post_content_image_reference WHERE post_id = ?", postId);
            jdbc.update("DELETE FROM post WHERE post_id = ?", postId);
        }
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM member_notification_setting WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
    }

    @Test
    @DisplayName("기기를 등록하면 플랫폼과 앱 버전이 저장되고, 비로그인은 401이다")
    void registerStoresDevice() throws Exception {
        String token = token("phone");
        register(author, token, "ios", "1.0.0").andExpect(status().isNoContent());

        assertThat(
                        jdbc.queryForMap(
                                "SELECT member_id, platform, app_version FROM app_push_device"
                                        + " WHERE token = ?",
                                token))
                .containsEntry("member_id", author.getMember().getId())
                .containsEntry("platform", "ios")
                .containsEntry("app_version", "1.0.0");
        mockMvc.perform(
                        post("/api/v1/push/devices")
                                .with(csrf())
                                .with(anonymous())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(token("anon"), "ios", null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Expo 토큰 모양이 아니거나 플랫폼이 틀리면 400이다")
    void rejectsInvalidDevice() throws Exception {
        register(author, "not-a-token", "ios", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PUSH_003"));
        register(author, token("web"), "web", null).andExpect(status().isBadRequest());
        assertThat(countOf(author)).isZero();
    }

    @Test
    @DisplayName("같은 기기를 다른 계정이 다시 등록하면 행은 하나이고 회원이 바뀐다")
    void reRegisterMovesDevice() throws Exception {
        String token = token("shared");
        register(author, token, "android", "1.0.0").andExpect(status().isNoContent());
        register(commenter, token, "android", "1.0.1").andExpect(status().isNoContent());

        assertThat(ownerOf(token)).containsExactly(commenter.getMember().getId());
    }

    @Test
    @DisplayName("회원당 최근 10개 기기만 남긴다")
    void keepsRecentTenDevices() throws Exception {
        for (int i = 0; i < 11; i++) {
            register(author, token("device" + i), "ios", null).andExpect(status().isNoContent());
        }
        assertThat(countOf(author)).isEqualTo(10);
        assertThat(ownerOf(token("device0"))).isEmpty();
    }

    @Test
    @DisplayName("삭제는 URL 인코딩된 토큰으로 내 기기만 지운다")
    void unregisterOnlyMine() throws Exception {
        String token = token("mine");
        register(author, token, "ios", null).andExpect(status().isNoContent());

        unregister(commenter, token).andExpect(status().isNoContent());
        assertThat(ownerOf(token)).hasSize(1);

        unregister(author, token).andExpect(status().isNoContent());
        assertThat(ownerOf(token)).isEmpty();
    }

    @Test
    @DisplayName("댓글 알림이 커밋되면 글쓴이 기기로 Expo 푸시가 가고 본문에 댓글 내용은 없다")
    void commentTriggersExpoPush() throws Exception {
        String token = token("author");
        register(author, token, "ios", null).andExpect(status().isNoContent());
        LocalDateTime before = lastUsedAt(token);
        answerOk();
        String post = createPost();

        comment(post, "비밀 이야기가 담긴 댓글");

        JsonNode message = sentMessages().get(0);
        assertThat(message.path("to").asText()).isEqualTo(token);
        assertThat(message.path("title").asText()).isEqualTo("눈팅");
        assertThat(message.path("body").asText()).isEqualTo("내 글에 새 댓글이 달렸어요");
        assertThat(message.path("data").path("url").asText())
                .isEqualTo("/posts/" + post + "#comments");
        assertThat(message.toString()).doesNotContain("비밀").doesNotContain(commenter.getNickname());
        waitUntil(() -> lastUsedAt(token).isAfter(before));
    }

    @Test
    @DisplayName("쪽지가 커밋되면 받는 사람 기기로 쪽지 화면 경로가 담긴 푸시가 가고 내용과 보낸 사람은 없다")
    void directMessageTriggersExpoPush() throws Exception {
        String token = token("receiver");
        register(author, token, "android", null).andExpect(status().isNoContent());
        answerOk();

        String messageId =
                directMessageService
                        .send(
                                commenter,
                                new DirectMessageSendRequest(
                                        author.getMember().getPublicId(), "비밀 쪽지", null))
                        .id();

        JsonNode message = sentMessages().get(0);
        assertThat(message.path("to").asText()).isEqualTo(token);
        assertThat(message.path("body").asText()).isEqualTo("새 쪽지가 도착했어요");
        assertThat(message.path("data").path("url").asText()).isEqualTo("/messages/" + messageId);
        assertThat(message.toString()).doesNotContain("비밀").doesNotContain(commenter.getNickname());
    }

    @Test
    @DisplayName("ticket이 DeviceNotRegistered면 그 토큰을 바로 지운다")
    void unregisteredTicketDeletesDevice() throws Exception {
        String token = token("uninstalled");
        register(author, token, "ios", null).andExpect(status().isNoContent());
        when(expoPushClient.post(eq(SEND), anyString()))
                .thenReturn(
                        new ExpoPushClient.Response(
                                200,
                                "{\"data\":[{\"status\":\"error\","
                                        + "\"details\":{\"error\":\"DeviceNotRegistered\"}}]}"));

        comment(createPost(), "댓글");

        waitUntil(() -> ownerOf(token).isEmpty());
    }

    @Test
    @DisplayName("receipt가 DeviceNotRegistered면 확인 시점에 그 토큰을 지운다")
    void unregisteredReceiptDeletesDevice() throws Exception {
        String token = token("late-gone");
        register(author, token, "ios", null).andExpect(status().isNoContent());
        when(expoPushClient.post(eq(SEND), anyString()))
                .thenReturn(
                        new ExpoPushClient.Response(
                                200, "{\"data\":[{\"status\":\"ok\",\"id\":\"ticket-1\"}]}"));
        when(expoPushClient.post(eq(RECEIPTS), anyString()))
                .thenReturn(
                        new ExpoPushClient.Response(
                                200,
                                "{\"data\":{\"ticket-1\":{\"status\":\"error\","
                                        + "\"details\":{\"error\":\"DeviceNotRegistered\"}}}}"));

        comment(createPost(), "댓글");

        verify(expoPushClient, timeout(5_000))
                .post(eq(RECEIPTS), argThat(body -> body.contains("ticket-1")));
        waitUntil(() -> ownerOf(token).isEmpty());
    }

    @Test
    @DisplayName("발송 뒤 같은 토큰으로 다시 등록한 기기는 늦게 온 receipt로 지우지 않는다")
    void receiptDoesNotDeleteReRegisteredDevice() throws Exception {
        String token = token("reinstalled");
        LocalDateTime sentAt = LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).minusMinutes(1);
        register(author, token, "ios", null).andExpect(status().isNoContent());
        when(expoPushClient.post(eq(RECEIPTS), anyString()))
                .thenReturn(
                        new ExpoPushClient.Response(
                                200,
                                "{\"data\":{\"old-ticket\":{\"status\":\"error\","
                                        + "\"details\":{\"error\":\"DeviceNotRegistered\"}}}}"));

        appPushListener.checkReceipts(java.util.Map.of("old-ticket", token), sentAt);
        assertThat(ownerOf(token)).hasSize(1);

        appPushListener.checkReceipts(
                java.util.Map.of("old-ticket", token),
                LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).plusMinutes(1));
        assertThat(ownerOf(token)).isEmpty();
    }

    @Test
    @DisplayName("Expo 토큰은 대소문자를 구분해 따로 저장한다")
    void tokenIsCaseSensitive() throws Exception {
        String upper = "ExponentPushToken[CASE-" + RUN + "]";
        String lower = "ExponentPushToken[case-" + RUN + "]";
        register(author, upper, "ios", null).andExpect(status().isNoContent());
        register(commenter, lower, "ios", null).andExpect(status().isNoContent());

        assertThat(ownerOf(upper)).containsExactly(author.getMember().getId());
        assertThat(ownerOf(lower)).containsExactly(commenter.getMember().getId());
    }

    @Test
    @DisplayName("탈퇴한 회원의 세션으로는 기기를 등록하지 못한다")
    void withdrawnMemberCannotRegister() throws Exception {
        jdbc.update(
                "UPDATE member SET status = 'WITHDRAWN' WHERE member_id = ?",
                author.getMember().getId());

        register(author, token("ghost"), "ios", null).andExpect(status().isUnauthorized());
        assertThat(countOf(author)).isZero();
    }

    @Test
    @DisplayName("Expo가 계속 503이어도 기기와 알림은 그대로다")
    void transientFailureKeepsDevice() throws Exception {
        String token = token("flaky");
        register(author, token, "ios", null).andExpect(status().isNoContent());
        when(expoPushClient.post(any(), anyString()))
                .thenReturn(new ExpoPushClient.Response(503, ""));

        comment(createPost(), "댓글");

        verify(expoPushClient, timeout(5_000).times(3)).post(eq(SEND), anyString());
        assertThat(ownerOf(token)).hasSize(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM notification WHERE receiver_id = ?",
                                Long.class,
                                author.getMember().getId()))
                .isEqualTo(1L);
    }

    @Test
    @DisplayName("회원 탈퇴는 그 회원의 기기를 지운다")
    void withdrawalDeletesDevices() throws Exception {
        register(author, token("leaving"), "ios", null).andExpect(status().isNoContent());
        Member member = author.getMember();

        transactionTemplate.executeWithoutResult(
                status ->
                        withdrawalRepository.erasePersonalData(
                                member.getId(),
                                member.getNickname(),
                                member.getEmail(),
                                List.of(member.getEmail()),
                                "withdrawn-" + member.getId() + "@withdrawn.invalid",
                                LocalDateTime.now()));

        assertThat(countOf(author)).isZero();
    }

    private void answerOk() throws Exception {
        when(expoPushClient.post(eq(SEND), anyString()))
                .thenReturn(
                        new ExpoPushClient.Response(
                                200, "{\"data\":[{\"status\":\"ok\",\"id\":\"ok-ticket\"}]}"));
        when(expoPushClient.post(eq(RECEIPTS), anyString()))
                .thenReturn(new ExpoPushClient.Response(200, "{\"data\":{}}"));
    }

    private JsonNode sentMessages() throws Exception {
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(expoPushClient, timeout(5_000)).post(eq(SEND), body.capture());
        return objectMapper.readTree(body.getValue());
    }

    private ResultActions register(
            CustomUserDetails member, String token, String platform, String appVersion)
            throws Exception {
        return mockMvc.perform(
                post("/api/v1/push/devices")
                        .with(csrf())
                        .with(user(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(token, platform, appVersion)));
    }

    private ResultActions unregister(CustomUserDetails member, String token) throws Exception {
        String encoded = token.replace("[", "%5B").replace("]", "%5D");
        return mockMvc.perform(
                delete(URI.create("/api/v1/push/devices/" + encoded))
                        .with(csrf())
                        .with(user(member)));
    }

    private String json(String token, String platform, String appVersion) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("token", token);
        body.put("platform", platform);
        body.put("appVersion", appVersion);
        return objectMapper.writeValueAsString(body);
    }

    private static String token(String device) {
        return "ExponentPushToken[" + device + "-" + RUN + "]";
    }

    private List<Long> ownerOf(String token) {
        return jdbc.queryForList(
                "SELECT member_id FROM app_push_device WHERE token = ?", Long.class, token);
    }

    private LocalDateTime lastUsedAt(String token) {
        return jdbc.queryForObject(
                "SELECT last_used_at FROM app_push_device WHERE token = ?",
                LocalDateTime.class,
                token);
    }

    private long countOf(CustomUserDetails member) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM app_push_device WHERE member_id = ?",
                Long.class,
                member.getMember().getId());
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("5초 안에 조건이 맞지 않았습니다.");
            }
            Thread.sleep(50);
        }
    }

    private Member saveMember(String label) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Member member =
                memberRepository.save(
                        Member.builder()
                                .email("app-push-" + suffix + "@example.com")
                                .password(passwordEncoder.encode("Password123!"))
                                .nickname(label + "-" + suffix)
                                .role(Role.ROLE_USER)
                                .status(MemberStatus.ACTIVE)
                                .build());
        memberIds.add(member.getId());
        return member;
    }

    private String createPost() {
        String publicId =
                postService
                        .createPost(
                                new PostCreateRequest(
                                        "FREE", "앱 푸시 테스트", "본문", false, null, List.of()),
                                author,
                                IP)
                        .publicId();
        postIds.add(publicId);
        return publicId;
    }

    private void comment(String postPublicId, String content) {
        commentService.createComment(
                postPublicId, new CommentCreateRequest(null, content, false, null), commenter, IP);
    }
}
