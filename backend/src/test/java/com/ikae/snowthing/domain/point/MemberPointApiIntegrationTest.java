package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.sun.net.httpserver.HttpServer;

/**
 * 내 포인트 조회 API (IKA-132). 실제 백엔드 컨텍스트(보안 설정 포함)에서 포인트 서비스 대신 이 테스트가 띄운 서버를 부른다.
 *
 * <p>포인트 서비스가 꺼져 있어도 조회는 빠르게 available:false를 돌려주고, 댓글 작성(적립 요청 적재 포함)은 영향을 받지 않는지 본다.
 */
@AutoConfigureMockMvc
class MemberPointApiIntegrationTest extends PointOutboxTestSupport {

    private static final String PATH = "/api/v1/members/me/points";
    private static final AtomicReference<String> seenPath = new AtomicReference<>();
    private static final int PORT;
    private static HttpServer stub;

    static {
        try {
            stub = startStub(0);
            PORT = stub.getAddress().getPort();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @DynamicPropertySource
    static void pointService(DynamicPropertyRegistry registry) {
        registry.add("snowthing.point.lookup.base-url", () -> "http://127.0.0.1:" + PORT);
        registry.add(
                "snowthing.point.lookup.token-secret",
                () -> "ika-132-integration-secret-0123456789abcdef");
    }

    @Autowired private MockMvc mockMvc;

    /** 포인트 서비스 흉내. 경로의 회원 번호를 그대로 돌려주고 잔액은 40점이다. */
    private static HttpServer startStub(int port) throws IOException {
        HttpServer server =
                HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext(
                "/internal/points/",
                exchange -> {
                    String path = exchange.getRequestURI().getPath();
                    seenPath.set(path);
                    String memberId = path.substring(path.lastIndexOf('/') + 1);
                    String auth = exchange.getRequestHeaders().getFirst("Authorization");
                    int status = auth != null && auth.startsWith("Bearer ") ? 200 : 401;
                    byte[] body =
                            ("{\"memberId\":" + memberId + ",\"balance\":40}")
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                });
        server.start();
        return server;
    }

    @AfterEach
    void restartStubIfStopped() throws IOException {
        if (stub == null) {
            stub = startStub(PORT);
        }
    }

    @AfterAll
    static void stopStub() {
        if (stub != null) {
            stub.stop(0);
        }
    }

    private static void stopPointService() {
        stub.stop(0);
        stub = null;
    }

    @Test
    @DisplayName("로그인하지 않으면 401이고 포인트 서비스를 부르지 않는다")
    void unauthenticated() throws Exception {
        seenPath.set(null);
        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        assertThat(seenPath.get()).isNull();
    }

    @Test
    @DisplayName("로그인한 회원의 memberId로 포인트 서비스를 불러 잔액을 돌려준다")
    void success() throws Exception {
        Member me = member("pt");

        mockMvc.perform(get(PATH).with(user(new CustomUserDetails(me))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(40))
                .andExpect(jsonPath("$.available").value(true));
        assertThat(seenPath.get()).isEqualTo("/internal/points/" + me.getId());
    }

    @Test
    @DisplayName("포인트 서비스가 꺼져 있으면 200 { balance: null, available: false }를 빠르게 돌려준다")
    void pointServiceDown() throws Exception {
        Member me = member("pd");
        stopPointService();

        long started = System.nanoTime();
        mockMvc.perform(get(PATH).with(user(new CustomUserDetails(me))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").isEmpty())
                .andExpect(jsonPath("$.available").value(false));
        long elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertThat(elapsedMs).isLessThan(2000L);
    }

    @Test
    @DisplayName("포인트 서비스가 꺼져 있어도 댓글 작성과 적립 요청 적재는 그대로다")
    void commentStillWorksWhenPointServiceIsDown() {
        stopPointService();
        Member writer = member("pc");
        String postPublicId = post(writer);

        long commentId = comment(postPublicId, writer, "포인트 서비스가 꺼져도 댓글은 써진다");

        assertThat(commentId).isPositive();
        assertThat(rows(commentId)).hasSize(1);
    }
}
