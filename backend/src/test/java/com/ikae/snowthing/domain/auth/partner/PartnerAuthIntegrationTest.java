package com.ikae.snowthing.domain.auth.partner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.app.Pkce;
import com.ikae.snowthing.domain.auth.partner.repository.PartnerWebhookOutboxRepository;
import com.ikae.snowthing.domain.auth.partner.webhook.PartnerWebhookProcessor;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.dto.MemberWithdrawalRequest;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberResortRepository;
import com.ikae.snowthing.domain.member.repository.MemberRidingStyleRepository;
import com.ikae.snowthing.domain.member.service.MemberService;
import com.ikae.snowthing.domain.member.service.MemberWithdrawalService;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.sun.net.httpserver.HttpServer;

/**
 * 파트너(파우더스) 계정 연결. 실제 Redis와 MySQL을 쓰고, 파트너 서버의 알림 수신은 이 테스트가 띄운 HTTP 서버가 받는다.
 *
 * <p>브라우저 쪽(동의 화면)은 웹 로그인 회원으로 CSRF 토큰과 함께, 서버끼리 교환은 CSRF 없이 부른다.
 */
@SpringBootTest(
        properties = {
            "snowthing.auth.partner.pairwise-secret=" + PartnerAuthIntegrationTest.PAIRWISE,
            "snowthing.auth.partner.clients.powders.name=powders",
            "snowthing.auth.partner.clients.powders.client-secret="
                    + PartnerAuthIntegrationTest.CLIENT_SECRET,
            "snowthing.auth.partner.clients.powders.redirect-uris=powders://link/callback",
            "snowthing.auth.partner.clients.powders.webhook-secret="
                    + PartnerAuthIntegrationTest.WEBHOOK_SECRET,
            "snowthing.auth.partner.clients.off.client-secret=",
            "snowthing.auth.partner.clients.off.redirect-uris=off://callback"
        })
@AutoConfigureMockMvc
class PartnerAuthIntegrationTest {

    static final String PAIRWISE = "test-pairwise-secret-0123456789-abcdefghijkl";
    static final String CLIENT_SECRET = "test-powders-client-secret-0123456789-abcdef";
    static final String WEBHOOK_SECRET = "test-powders-webhook-secret-0123456789-abcd";
    private static final String EMAIL = "partner-link@snowthing.com";
    private static final String PASSWORD = "Password123!";
    private static final String REDIRECT = "powders://link/callback";
    private static final String VERIFIER = "powders-link-code-verifier-0123456789-abcdefghijk";
    private static final String CHALLENGE = Pkce.s256(VERIFIER);
    private static final String STATE = "state-0123456789abcdef";

    private static final HttpServer PARTNER;
    private static final List<Received> RECEIVED = new CopyOnWriteArrayList<>();
    private static final AtomicInteger FAILURES_LEFT = new AtomicInteger();
    private static volatile Runnable onReceive = () -> {};

    static {
        try {
            PARTNER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        PARTNER.createContext(
                "/v1/webhooks/snowthing/member-deleted",
                exchange -> {
                    try (InputStream body = exchange.getRequestBody()) {
                        RECEIVED.add(
                                new Received(
                                        new String(body.readAllBytes(), StandardCharsets.UTF_8),
                                        exchange.getRequestHeaders()
                                                .getFirst("X-Snowthing-Timestamp"),
                                        exchange.getRequestHeaders()
                                                .getFirst("X-Snowthing-Signature"),
                                        exchange.getRequestHeaders()
                                                .getFirst("X-Snowthing-Event-Id"),
                                        exchange.getRequestHeaders()
                                                .getFirst("X-Snowthing-Event")));
                    }
                    onReceive.run();
                    int status = FAILURES_LEFT.getAndDecrement() > 0 ? 500 : 204;
                    exchange.sendResponseHeaders(status, -1);
                    exchange.close();
                });
        PARTNER.start();
    }

    @DynamicPropertySource
    static void partnerWebhook(DynamicPropertyRegistry registry) {
        registry.add(
                "snowthing.auth.partner.clients.powders.webhook-url",
                () ->
                        "http://127.0.0.1:"
                                + PARTNER.getAddress().getPort()
                                + "/v1/webhooks/snowthing/member-deleted");
    }

    @AfterAll
    static void stopPartner() {
        PARTNER.stop(0);
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberResortRepository memberResortRepository;
    @Autowired private MemberRidingStyleRepository memberRidingStyleRepository;
    @Autowired private MemberWithdrawalService withdrawalService;
    @Autowired private PartnerAuthorizationStore store;
    @Autowired private PartnerWebhookProcessor webhookProcessor;
    @Autowired private PartnerWebhookOutboxRepository webhookOutbox;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;

    private Member member;

    @BeforeEach
    void setUp() {
        cleanUp();
        RECEIVED.clear();
        FAILURES_LEFT.set(0);
        onReceive = () -> {};
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(EMAIL)
                        .password(PASSWORD)
                        .nickname("파우더보더")
                        .build());
        member = memberRepository.findByEmail(EMAIL).orElseThrow();
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    private void cleanUp() {
        jdbc.update("DELETE FROM partner_webhook_outbox");
        jdbc.update("DELETE FROM partner_connection");
        jdbc.update("DELETE FROM withdrawn_email");
        jdbc.update("DELETE FROM profile_image_cleanup");
        memberResortRepository.deleteAll();
        memberRidingStyleRepository.deleteAll();
        memberRepository.deleteAll();
        for (String pattern :
                new String[] {
                    PartnerAuthorizationStore.REQUEST_PREFIX + "*",
                    PartnerAuthorizationStore.CODE_PREFIX + "*"
                }) {
            Set<String> keys = redis.keys(pattern);
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        }
    }

    private ResultActions authorize(Map<String, String> params) throws Exception {
        var request = get("/api/v1/auth/partner/authorize");
        params.forEach(request::param);
        return mockMvc.perform(request);
    }

    private static Map<String, String> validParams() {
        return Map.of(
                "client_id", "powders",
                "redirect_uri", REDIRECT,
                "code_challenge", CHALLENGE,
                "code_challenge_method", "S256",
                "state", STATE);
    }

    private static Map<String, String> query(String location) {
        return UriComponentsBuilder.fromUriString(location)
                .build()
                .getQueryParams()
                .toSingleValueMap();
    }

    /** 시작해서 동의 화면 요청 ID를 받는다. */
    private String startRequest() throws Exception {
        MvcResult result = authorize(validParams()).andExpect(status().isFound()).andReturn();
        String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(URI.create(location).getPath()).isEqualTo("/partner/authorize");
        return query(location).get("request");
    }

    /** 지금 동의 화면처럼 보여 준 항목을 함께 보낸다. */
    private String approve(String requestId) throws Exception {
        return approve(
                requestId,
                objectMapper.writeValueAsString(Map.of("scope", PartnerAuthService.SCOPE)));
    }

    /** body가 null이면 IKA-234 전 화면처럼 본문 없이 보낸다. */
    private String approve(String requestId, String body) throws Exception {
        var request =
                post("/api/v1/auth/partner/requests/{id}/approve", requestId)
                        .with(user(new CustomUserDetails(member)))
                        .with(csrf());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .get("redirectUrl")
                .asText();
    }

    private ResultActions token(String code, String verifier, String secret) throws Exception {
        return mockMvc.perform(
                post("/api/v1/auth/partner/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                objectMapper.writeValueAsString(
                                        Map.of(
                                                "client_id", "powders",
                                                "client_secret", secret,
                                                "code", code,
                                                "code_verifier", verifier))));
    }

    @Test
    @DisplayName("시작, 동의, 서버 교환을 거치면 가명 ID와 닉네임만 받고 눈팅 토큰과 내부 ID는 나가지 않는다")
    void fullFlow_ReturnsPseudonymousIdAndNickname() throws Exception {
        String requestId = startRequest();

        mockMvc.perform(
                        get("/api/v1/auth/partner/requests/{id}", requestId)
                                .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientName").value("powders"))
                .andExpect(jsonPath("$.alreadyConnected").value(false));

        String redirectUrl = approve(requestId);
        assertThat(redirectUrl).startsWith(REDIRECT + "?");
        Map<String, String> callback = query(redirectUrl);
        assertThat(callback.get("state")).isEqualTo(STATE);
        String code = callback.get("code");

        MvcResult result =
                token(code, VERIFIER, CLIENT_SECRET).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getCookies()).isEmpty();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        String subject = body.get("snowthingUserId").asText();
        assertThat(subject)
                .isEqualTo(PartnerSubjects.subject(PAIRWISE, member.getId(), "powders"))
                .hasSize(43)
                .isNotEqualTo(String.valueOf(member.getId()))
                .isNotEqualTo(member.getPublicId());
        assertThat(body.get("nickname").asText()).isEqualTo("파우더보더");
        assertThat(body.has("accessToken")).isFalse();
        assertThat(body.has("refreshToken")).isFalse();
        assertThat(body.size()).isEqualTo(3);
        assertThat(body.get("connectedAt").asLong()).isEqualTo(consentedAtMillis());

        // 코드는 한 번만 쓴다.
        token(code, VERIFIER, CLIENT_SECRET).andExpect(status().isBadRequest());

        // 동의 기록이 남는다.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT scope FROM partner_connection WHERE member_id = ?",
                                String.class,
                                member.getId()))
                .isEqualTo(PartnerAuthService.SCOPE);
    }

    @Test
    @DisplayName("새 항목을 보여 주지 않은 동의 화면(본문 없음, 다른 항목)의 동의는 예전 항목만 남긴다")
    void approve_FromOldScreen_KeepsLegacyScope() throws Exception {
        approve(startRequest(), null);
        assertThat(storedScope()).isEqualTo(PartnerAuthService.LEGACY_SCOPE);

        approve(startRequest(), objectMapper.writeValueAsString(Map.of("scope", "nickname")));
        assertThat(storedScope()).isEqualTo(PartnerAuthService.LEGACY_SCOPE);

        // 새 화면에서 다시 동의하면 설질 제보 올리기가 더해진다.
        approve(startRequest());
        assertThat(storedScope()).isEqualTo(PartnerAuthService.SCOPE);
    }

    private String storedScope() {
        return jdbc.queryForObject(
                "SELECT scope FROM partner_connection WHERE member_id = ?",
                String.class,
                member.getId());
    }

    @Test
    @DisplayName("다시 연결해도 같은 가명 ID를 받는다")
    void reconnect_KeepsSameSubject() throws Exception {
        String first =
                token(query(approve(startRequest())).get("code"), VERIFIER, CLIENT_SECRET)
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        mockMvc.perform(
                        delete("/api/v1/auth/partner/connections/powders")
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf()))
                .andExpect(status().isNoContent());
        String second =
                token(query(approve(startRequest())).get("code"), VERIFIER, CLIENT_SECRET)
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(objectMapper.readTree(second).get("snowthingUserId"))
                .isEqualTo(objectMapper.readTree(first).get("snowthingUserId"));
    }

    @Test
    @DisplayName("등록되지 않은 클라이언트와 허용 목록 밖 반환 주소는 그 주소로 보내지 않고 눈팅 화면에 오류를 보인다")
    void authorize_RejectsUnknownClientAndRedirect() throws Exception {
        for (Map<String, String> params :
                List.of(
                        Map.of("client_id", "evil", "redirect_uri", REDIRECT),
                        Map.of("client_id", "powders", "redirect_uri", "https://evil.example/cb"),
                        Map.of("client_id", "off", "redirect_uri", "off://callback"))) {
            String location =
                    authorize(params)
                            .andExpect(status().isFound())
                            .andReturn()
                            .getResponse()
                            .getHeader(HttpHeaders.LOCATION);
            assertThat(URI.create(location).getPath()).isEqualTo("/partner/authorize");
            assertThat(query(location).get("error")).startsWith("PARTNER_");
        }
    }

    @Test
    @DisplayName("PKCE S256이나 state가 없으면 반환 주소로 invalid_request를 보낸다")
    void authorize_RequiresPkceAndState() throws Exception {
        String noPkce =
                authorize(
                                Map.of(
                                        "client_id", "powders",
                                        "redirect_uri", REDIRECT,
                                        "code_challenge", CHALLENGE,
                                        "code_challenge_method", "plain",
                                        "state", STATE))
                        .andExpect(status().isFound())
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.LOCATION);
        assertThat(noPkce).startsWith(REDIRECT);
        assertThat(query(noPkce))
                .containsEntry("error", "invalid_request")
                .containsEntry("state", STATE);

        String noState =
                authorize(
                                Map.of(
                                        "client_id",
                                        "powders",
                                        "redirect_uri",
                                        REDIRECT,
                                        "code_challenge",
                                        CHALLENGE,
                                        "code_challenge_method",
                                        "S256"))
                        .andReturn()
                        .getResponse()
                        .getHeader(HttpHeaders.LOCATION);
        assertThat(query(noState)).containsEntry("error", "invalid_request");
    }

    @Test
    @DisplayName("동의 화면 API는 로그인해야 쓰고, 동의는 CSRF 토큰이 있어야 한다")
    void consent_RequiresLoginAndCsrf() throws Exception {
        String requestId = startRequest();
        mockMvc.perform(get("/api/v1/auth/partner/requests/{id}", requestId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(
                        post("/api/v1/auth/partner/requests/{id}/approve", requestId)
                                .with(user(new CustomUserDetails(member))))
                .andExpect(status().isForbidden());
        // 요청은 아직 남아 있어 로그인 뒤 동의할 수 있다.
        assertThat(store.peekRequest(requestId)).isPresent();
    }

    @Test
    @DisplayName("거절하면 반환 주소로 access_denied와 state를 보내고 동의 기록을 남기지 않는다")
    void deny_RedirectsWithAccessDenied() throws Exception {
        String requestId = startRequest();
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/partner/requests/{id}/deny", requestId)
                                        .with(user(new CustomUserDetails(member)))
                                        .with(csrf()))
                        .andExpect(status().isOk())
                        .andReturn();
        String redirectUrl =
                objectMapper
                        .readTree(result.getResponse().getContentAsString())
                        .get("redirectUrl")
                        .asText();
        assertThat(query(redirectUrl))
                .containsEntry("error", "access_denied")
                .containsEntry("state", STATE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM partner_connection", Integer.class))
                .isZero();
        // 한 번 쓴 요청으로는 다시 동의할 수 없다.
        mockMvc.perform(
                        post("/api/v1/auth/partner/requests/{id}/approve", requestId)
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("교환은 비밀값, verifier, 클라이언트가 모두 맞아야 하고 틀린 시도에도 코드는 지워진다")
    void token_RejectsWrongSecretOrVerifier() throws Exception {
        String code = query(approve(startRequest())).get("code");
        token(code, VERIFIER, "wrong-secret").andExpect(status().isUnauthorized());
        token(code, "wrong-verifier-0123456789-0123456789-abcdefgh", CLIENT_SECRET)
                .andExpect(status().isBadRequest());
        // 틀린 verifier 시도로 코드가 지워져 맞는 verifier로도 다시 쓸 수 없다.
        token(code, VERIFIER, CLIENT_SECRET).andExpect(status().isBadRequest());

        String otherClientCode = store.issueCode("other", CHALLENGE, member.getPublicId());
        token(otherClientCode, VERIFIER, CLIENT_SECRET).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("마이페이지에서 연결된 앱을 보고 끊으면 이후 교환이 막히고 파트너에 서명된 알림이 간다")
    void disconnect_BlocksExchangeAndNotifiesPartner() throws Exception {
        String code = query(approve(startRequest())).get("code");
        mockMvc.perform(
                        get("/api/v1/auth/partner/connections")
                                .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].clientId").value("powders"))
                .andExpect(jsonPath("$[0].name").value("powders"))
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(
                        delete("/api/v1/auth/partner/connections/powders")
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(
                        delete("/api/v1/auth/partner/connections/powders")
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/auth/partner/connections")
                                .with(user(new CustomUserDetails(member))))
                .andExpect(jsonPath("$.length()").value(0));

        token(code, VERIFIER, CLIENT_SECRET).andExpect(status().isBadRequest());

        assertThat(webhookProcessor.processBatch()).isEqualTo(1);
        assertThat(RECEIVED).hasSize(1);
        Received received = RECEIVED.get(0);
        assertThat(received.event()).isEqualTo("connection.revoked");
        assertThat(received.body())
                .isEqualTo(
                        "{\"snowthingUserId\":\""
                                + PartnerSubjects.subject(PAIRWISE, member.getId(), "powders")
                                + "\",\"event\":\"connection.revoked\",\"connectedAt\":"
                                + consentedAtMillis()
                                + "}");
        assertSigned(received);
    }

    @Test
    @DisplayName("탈퇴하면 연결이 끊기고 탈퇴 알림이 쌓인다. 파트너가 실패하면 다시 보내 같은 알림 ID로 성공한다")
    void withdrawal_QueuesWebhookAndRetries() throws Exception {
        token(query(approve(startRequest())).get("code"), VERIFIER, CLIENT_SECRET)
                .andExpect(status().isOk());

        withdrawalService.withdraw(member.getId(), new MemberWithdrawalRequest(PASSWORD, null));

        assertThat(
                        jdbc.queryForObject(
                                "SELECT revoke_reason FROM partner_connection WHERE member_id = ?",
                                String.class,
                                member.getId()))
                .isEqualTo("WITHDRAWN");

        FAILURES_LEFT.set(1);
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        assertThat(webhookProcessor.processBatch(now)).isEqualTo(1);
        Map<String, Object> row =
                jdbc.queryForMap(
                        "SELECT status, attempts, last_error_code, due_at FROM"
                                + " partner_webhook_outbox");
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat(row.get("last_error_code")).isEqualTo("HTTP_500");

        // 백오프가 지나기 전에는 다시 보내지 않는다.
        assertThat(webhookProcessor.processBatch(now)).isZero();
        assertThat(webhookProcessor.processBatch(now.plusHours(2))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM partner_webhook_outbox", String.class))
                .isEqualTo("SENT");

        assertThat(RECEIVED).hasSize(2);
        assertThat(RECEIVED.get(0).eventId()).isEqualTo(RECEIVED.get(1).eventId());
        assertThat(RECEIVED.get(1).event()).isEqualTo("member.deleted");
        assertSigned(RECEIVED.get(1));
    }

    @Test
    @DisplayName("연결을 끊은 뒤 알림을 보내기 전에 다시 연결하면 이전 해제 알림은 보내지 않는다")
    void reconnect_SupersedesPendingRevocation() throws Exception {
        approve(startRequest());
        mockMvc.perform(
                        delete("/api/v1/auth/partner/connections/powders")
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf()))
                .andExpect(status().isNoContent());

        approve(startRequest());

        assertThat(webhookProcessor.processBatch()).isZero();
        assertThat(RECEIVED).isEmpty();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT last_error_code FROM partner_webhook_outbox", String.class))
                .isEqualTo("SUPERSEDED");
    }

    @Test
    @DisplayName("한 번에 선점한 알림을 보내는 사이 다시 연결해 취소된 알림은 보내지 않는다")
    void claimedButSupersededRow_IsNotSent() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusSeconds(1);
        webhookOutbox.insert(
                "00000000-0000-0000-0000-000000000001",
                "powders",
                "CONNECTION_REVOKED",
                "subject-a",
                now,
                now);
        webhookOutbox.insert(
                "00000000-0000-0000-0000-000000000002",
                "powders",
                "CONNECTION_REVOKED",
                "subject-b",
                now,
                now);
        // 첫 알림을 받는 동안 두 번째 알림의 회원이 다시 연결한다.
        onReceive =
                () ->
                        webhookOutbox.supersede(
                                "powders", "subject-b", LocalDateTime.now(ZoneId.of("Asia/Seoul")));

        assertThat(webhookProcessor.processBatch()).isEqualTo(2);

        assertThat(RECEIVED).hasSize(1);
        assertThat(RECEIVED.get(0).body()).contains("subject-a");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM partner_webhook_outbox WHERE subject = 'subject-b'",
                                String.class))
                .isEqualTo("FAILED");
    }

    @Test
    @DisplayName("탈퇴한 회원은 남아 있던 동의 화면에서 동의할 수 없다")
    void approve_RejectsWithdrawnMember() throws Exception {
        String requestId = startRequest();
        withdrawalService.withdraw(member.getId(), new MemberWithdrawalRequest(PASSWORD, null));

        mockMvc.perform(
                        post("/api/v1/auth/partner/requests/{id}/approve", requestId)
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf()))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM partner_connection", Integer.class))
                .isZero();
    }

    @Test
    @DisplayName("끊고 다시 연결하면 connectedAt이 커지고, 이전 연결의 해제 알림은 이전 connectedAt을 실어 파트너가 무시할 수 있다")
    void reconnect_RaisesConnectedAtAboveStaleRevocation() throws Exception {
        JsonNode first =
                objectMapper.readTree(
                        token(query(approve(startRequest())).get("code"), VERIFIER, CLIENT_SECRET)
                                .andReturn()
                                .getResponse()
                                .getContentAsString());
        mockMvc.perform(
                        delete("/api/v1/auth/partner/connections/powders")
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf()))
                .andExpect(status().isNoContent());
        // 해제 알림이 이미 전송 중이라 재연결로 취소되지 않고 재연결 뒤에 도착하는 경우를 흉내 낸다.
        long staleConnectedAt =
                PartnerAuthService.epochMillis(
                        jdbc.queryForObject(
                                "SELECT connected_at FROM partner_webhook_outbox",
                                LocalDateTime.class));
        jdbc.update("DELETE FROM partner_webhook_outbox");

        JsonNode second =
                objectMapper.readTree(
                        token(query(approve(startRequest())).get("code"), VERIFIER, CLIENT_SECRET)
                                .andReturn()
                                .getResponse()
                                .getContentAsString());

        assertThat(staleConnectedAt).isEqualTo(first.get("connectedAt").asLong());
        assertThat(second.get("connectedAt").asLong()).isGreaterThan(staleConnectedAt);
    }

    private long consentedAtMillis() {
        return PartnerAuthService.epochMillis(
                jdbc.queryForObject(
                        "SELECT consented_at FROM partner_connection WHERE member_id = ?",
                        LocalDateTime.class,
                        member.getId()));
    }

    private static void assertSigned(Received received) {
        long timestamp = Long.parseLong(received.timestamp());
        assertThat(Math.abs(Instant.now().getEpochSecond() - timestamp)).isLessThan(60);
        assertThat(received.signature())
                .isEqualTo(
                        PartnerWebhookSignature.sign(WEBHOOK_SECRET, timestamp, received.body()));
    }

    private record Received(
            String body, String timestamp, String signature, String eventId, String event) {}
}
