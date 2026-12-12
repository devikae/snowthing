package com.ikae.snowthing.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.chat.dto.ChatErrorResponse;
import com.ikae.snowthing.domain.chat.dto.ChatMessageRequest;
import com.ikae.snowthing.domain.chat.dto.ChatMessageResponse;
import com.ikae.snowthing.domain.chat.service.ChatService;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.service.MemberService;
import com.ikae.snowthing.global.config.websocket.ChatSessionRevocationRegistry;
import com.ikae.snowthing.global.security.MemberSessionRegistry;
import com.ikae.snowthing.global.security.token.AccessTokenService;
import com.ikae.snowthing.global.security.token.AccessTokenTestSupport;
import com.ikae.snowthing.global.security.token.RefreshTokenStore;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * 채팅이 세션 없이 액세스 토큰으로 동작하는지 실제 서버와 WebSocket으로 확인한다(IKA-138, 설계 9장). 리프레시 family는 실제 Redis에 둔다.
 *
 * <p>요청에는 세션 쿠키 없이 액세스 쿠키만 싣는다.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "snowthing.auth.token.enabled=true")
@ActiveProfiles("test")
class WebSocketChatTokenIntegrationTest {

    private static final String EMAIL = "chat-token@snowthing.org";
    private static final String NICKNAME = "토큰라이더";

    @LocalServerPort private int port;

    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private ChatService chatService;
    @Autowired private AccessTokenService accessTokenService;
    @Autowired private RefreshTokenStore refreshTokenStore;
    @Autowired private MemberSessionRegistry memberSessionRegistry;
    @Autowired private StringRedisTemplate redis;
    @Autowired private ChatSessionRevocationRegistry chatSessionRevocationRegistry;

    private WebSocketStompClient stompClient;
    private Member member;
    private String sid;

    @BeforeEach
    void setUp() {
        chatService.clearCache();
        memberRepository.deleteAll();
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(EMAIL)
                        .password("Password123!")
                        .nickname(NICKNAME)
                        .build());
        member = memberRepository.findByEmail(EMAIL).orElseThrow();
        sid = RefreshTokenStore.newFamilyId();
        refreshTokenStore.issue(sid, member.getPublicId(), false, Instant.now());
        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setMessageConverter(new MappingJackson2MessageConverter());
    }

    @AfterEach
    void tearDown() {
        stompClient.stop();
        memberRepository.deleteAll();
        Set<String> keys = redis.keys("auth:rt:*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    private String wsUrl() {
        return "ws://localhost:" + port + "/ws-chat";
    }

    private String accessCookie(String token) {
        return "SNOWTHING_ACCESS=" + token;
    }

    private String validToken() {
        return accessTokenService.issue(member.getPublicId(), sid, Instant.now());
    }

    private StompSession connect(String cookie) throws Exception {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add(HttpHeaders.ORIGIN, "http://localhost:3000");
        if (cookie != null) {
            headers.add(HttpHeaders.COOKIE, cookie);
        }
        return stompClient
                .connectAsync(wsUrl(), headers, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    /** 메시지를 보내 방송된 보낸 사람 닉네임이나 개인 오류 코드를 돌려준다. */
    private String sendAndObserve(StompSession session, String content) throws Exception {
        BlockingQueue<String> results = new LinkedBlockingQueue<>();
        session.subscribe(
                "/sub/chat/main",
                handler(
                        ChatMessageResponse.class,
                        p -> results.add("nick:" + p.sender().nickname())));
        session.subscribe(
                "/user/queue/errors",
                handler(ChatErrorResponse.class, p -> results.add("error:" + p.code())));
        Thread.sleep(300);
        session.send("/pub/chat/messages", new ChatMessageRequest(null, content));
        return results.poll(5, TimeUnit.SECONDS);
    }

    private static <T> StompFrameHandler handler(
            Class<T> type, java.util.function.Consumer<T> sink) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return type;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                sink.accept(type.cast(payload));
            }
        };
    }

    private static void awaitDisconnected(StompSession session) throws InterruptedException {
        for (int i = 0; i < 50 && session.isConnected(); i++) {
            Thread.sleep(100);
        }
    }

    @Test
    @DisplayName("세션 없이 유효한 액세스 쿠키로 붙으면 회원으로 메시지를 보낸다")
    void validToken_ConnectsAsMember() throws Exception {
        StompSession session = connect(accessCookie(validToken()));

        assertThat(sendAndObserve(session, "토큰으로 인사")).isEqualTo("nick:" + NICKNAME);
    }

    @Test
    @DisplayName("토큰이 없으면 비회원으로 붙는다(회원 닉네임으로 나가지 않음)")
    void noToken_ConnectsAsGuest() throws Exception {
        StompSession session = connect(null);

        assertThat(sendAndObserve(session, "비회원 인사")).isNotEqualTo("nick:" + NICKNAME);
    }

    @Test
    @DisplayName("만료된 액세스 쿠키로 붙으면 비회원으로 붙는다")
    void expiredToken_ConnectsAsGuest() throws Exception {
        String expired =
                AccessTokenTestSupport.issueAt(
                        accessTokenService,
                        member.getPublicId(),
                        sid,
                        Instant.now(),
                        Instant.now().minus(Duration.ofMinutes(20)));

        StompSession session = connect(accessCookie(expired));

        assertThat(sendAndObserve(session, "만료 인사")).isNotEqualTo("nick:" + NICKNAME);
    }

    @Test
    @DisplayName("다른 키로 서명한 위조 토큰으로 붙으면 비회원으로 붙는다")
    void forgedToken_ConnectsAsGuest() throws Exception {
        ECKey key = new ECKeyGenerator(Curve.P_256).keyID("attacker").generate();
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256)
                                .keyID("attacker")
                                .type(JOSEObjectType.JWT)
                                .build(),
                        new JWTClaimsSet.Builder()
                                .issuer("snowthing")
                                .audience("snowthing-api")
                                .subject(member.getPublicId())
                                .claim("sid", sid)
                                .claim("auth_time", Instant.now().getEpochSecond())
                                .jwtID("forged")
                                .issueTime(new Date())
                                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                                .build());
        jwt.sign(new ECDSASigner(key));

        StompSession session = connect(accessCookie(jwt.serialize()));

        assertThat(sendAndObserve(session, "위조 인사")).isNotEqualTo("nick:" + NICKNAME);
    }

    @Test
    @DisplayName("허용하지 않은 Origin의 핸드셰이크는 거절된다")
    void otherOrigin_Rejected() {
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.add(HttpHeaders.ORIGIN, "https://evil.example");
        headers.add(HttpHeaders.COOKIE, accessCookie(validToken()));

        assertThatThrownBy(
                        () ->
                                stompClient
                                        .connectAsync(
                                                wsUrl(),
                                                headers,
                                                new StompSessionHandlerAdapter() {})
                                        .get(5, TimeUnit.SECONDS))
                .isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("로그아웃하면 그 sid로 붙은 채팅 연결이 끊기고 리프레시 family도 지워진다")
    void logout_DisconnectsBySid() throws Exception {
        String token = validToken();
        StompSession session = connect(accessCookie(token));
        assertThat(session.isConnected()).isTrue();

        HttpClient http = HttpClient.newHttpClient();
        HttpResponse<String> csrf =
                http.send(
                        HttpRequest.newBuilder(
                                        URI.create("http://localhost:" + port + "/api/v1/csrf"))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        String xsrfCookie = csrf.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
        String xsrfToken = objectMapper.readTree(csrf.body()).get("token").asText();
        HttpResponse<String> logout =
                http.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://localhost:" + port + "/api/v1/auth/logout"))
                                .header("X-XSRF-TOKEN", xsrfToken)
                                .header("Cookie", xsrfCookie + "; " + accessCookie(token))
                                .POST(HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(logout.statusCode()).isEqualTo(200);

        awaitDisconnected(session);
        assertThat(session.isConnected()).isFalse();
        assertThat(redis.hasKey("auth:rt:fam:" + sid)).isFalse();
    }

    @Test
    @DisplayName("액세스 쿠키가 만료된 채로 로그아웃해도 그 sid의 채팅 연결이 끊긴다")
    void logoutWithExpiredAccess_DisconnectsBySid() throws Exception {
        StompSession session = connect(accessCookie(validToken()));
        assertThat(session.isConnected()).isTrue();
        String expired =
                AccessTokenTestSupport.issueAt(
                        accessTokenService,
                        member.getPublicId(),
                        sid,
                        Instant.now(),
                        Instant.now().minus(Duration.ofMinutes(20)));

        assertThat(logout(expired)).isEqualTo(200);

        awaitDisconnected(session);
        assertThat(session.isConnected()).isFalse();
        assertThat(redis.hasKey("auth:rt:fam:" + sid)).isFalse();
    }

    private int logout(String accessToken) throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        HttpResponse<String> csrf =
                http.send(
                        HttpRequest.newBuilder(
                                        URI.create("http://localhost:" + port + "/api/v1/csrf"))
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        String xsrfCookie = csrf.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
        String xsrfToken = objectMapper.readTree(csrf.body()).get("token").asText();
        return http.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://localhost:" + port + "/api/v1/auth/logout"))
                                .header("X-XSRF-TOKEN", xsrfToken)
                                .header("Cookie", xsrfCookie + "; " + accessCookie(accessToken))
                                .POST(HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString())
                .statusCode();
    }

    @Test
    @DisplayName("로그아웃 표시(sid 폐기)가 끊기 전에 도착한 SEND도 거절한다")
    void revokedSid_SendRejected() throws Exception {
        StompSession session = connect(accessCookie(validToken()));

        chatSessionRevocationRegistry.revoke(sid);

        assertThat(sendAndObserve(session, "로그아웃 뒤 인사")).isEqualTo("error:CHAT_006");
    }

    @Test
    @DisplayName("강제 로그아웃(정지, 비밀번호 변경 등)은 토큰으로 붙은 연결을 회원 기준으로 끊는다")
    void forcedLogout_DisconnectsTokenConnection() throws Exception {
        StompSession session = connect(accessCookie(validToken()));
        assertThat(session.isConnected()).isTrue();

        memberSessionRegistry.invalidateAll(member.getPublicId());

        awaitDisconnected(session);
        assertThat(session.isConnected()).isFalse();
    }

    @Test
    @DisplayName("정지된 회원은 연결이 남아 있어도 다음 메시지가 거절된다")
    void suspendedAfterConnect_SendRejected() throws Exception {
        StompSession session = connect(accessCookie(validToken()));
        Member current = memberRepository.findByEmail(EMAIL).orElseThrow();
        current.suspend();
        memberRepository.save(current);

        String result = sendAndObserve(session, "정지 뒤 인사");

        assertThat(result).isEqualTo("error:CHAT_006");
    }
}
