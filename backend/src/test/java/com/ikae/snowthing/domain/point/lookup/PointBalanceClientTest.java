package com.ikae.snowthing.domain.point.lookup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.point.dto.MyPointResponse;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * 포인트 서비스 호출과 실패 처리 (IKA-132). 포인트 서비스 대신 이 테스트가 띄운 로컬 서버를 부른다.
 *
 * <p>실패(시간 초과, 연결 거부, 401, 5xx, 이상한 본문)는 모두 예외 없이 {balance: null, available: false}가 되고, 한 번만
 * 부른다(재시도 없음).
 */
@ExtendWith(OutputCaptureExtension.class)
class PointBalanceClientTest {

    private static final String SECRET = "ika-132-backend-test-secret-0123456789abc";

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private PointBalanceClient client(String baseUrl, String secret) {
        PointLookupProperties properties = new PointLookupProperties(baseUrl, secret);
        return new PointBalanceClient(
                properties, new PointServiceTokenIssuer(properties, new ObjectMapper()));
    }

    private PointBalanceClient client() {
        return client("http://127.0.0.1:" + server.getAddress().getPort(), SECRET);
    }

    private void respond(int status, String body, Duration delay) {
        server.createContext(
                "/internal/points/",
                exchange -> {
                    calls.incrementAndGet();
                    authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    path.set(exchange.getRequestURI().getPath());
                    sleep(delay);
                    write(exchange, status, body);
                });
    }

    @Test
    @DisplayName("성공: 회원 경로로 Bearer 토큰을 붙여 부르고 잔액을 돌려준다")
    void success() {
        respond(200, "{\"memberId\":42,\"balance\":40}", Duration.ZERO);

        MyPointResponse response = client().fetch(42L);

        assertThat(response).isEqualTo(new MyPointResponse(40L, true));
        assertThat(path.get()).isEqualTo("/internal/points/42");
        assertThat(authorization.get()).startsWith("Bearer ").hasSizeGreaterThan(100);
    }

    @Test
    @DisplayName("잔액 0은 그대로 0이다(모름과 구분)")
    void zeroBalance() {
        respond(200, "{\"memberId\":42,\"balance\":0}", Duration.ZERO);

        assertThat(client().fetch(42L)).isEqualTo(new MyPointResponse(0L, true));
    }

    @Test
    @DisplayName("응답이 1초 안에 오지 않으면 기다리지 않고 unavailable이다")
    void timeout() {
        respond(200, "{\"memberId\":42,\"balance\":40}", Duration.ofSeconds(4));

        long started = System.nanoTime();
        MyPointResponse response = client().fetch(42L);
        long elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertThat(response).isEqualTo(MyPointResponse.unavailable());
        // 응답 제한 1초 + 여유. 서버가 4초 뒤에 답하므로 제한이 없으면 4초를 넘긴다.
        assertThat(elapsedMs).isBetween(900L, 2500L);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("연결이 거부되면 바로 unavailable이다")
    void connectionRefused() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }

        long started = System.nanoTime();
        MyPointResponse response = client("http://127.0.0.1:" + closedPort, SECRET).fetch(42L);
        long elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertThat(response).isEqualTo(MyPointResponse.unavailable());
        assertThat(elapsedMs).isLessThan(1500L);
    }

    @Test
    @DisplayName("401은 재시도 없이 unavailable이고, 로그에 토큰과 비밀값을 남기지 않는다")
    void unauthorized(CapturedOutput output) {
        respond(401, "", Duration.ZERO);

        assertThat(client().fetch(42L)).isEqualTo(MyPointResponse.unavailable());
        assertThat(calls.get()).isEqualTo(1);
        assertThat(output.getOut())
                .contains("point lookup unavailable")
                .contains("status 401")
                .doesNotContain(SECRET)
                .doesNotContain(authorization.get().substring("Bearer ".length()));
    }

    @Test
    @DisplayName("5xx와 다른 회원의 응답, 음수 잔액, 깨진 본문은 unavailable이다")
    void serverErrorsAndBadBodies() {
        respond(503, "{\"error\":\"down\"}", Duration.ZERO);
        assertThat(client().fetch(42L)).isEqualTo(MyPointResponse.unavailable());
        server.removeContext("/internal/points/");

        for (String body :
                new String[] {
                    "{\"memberId\":43,\"balance\":40}",
                    "{\"memberId\":42,\"balance\":-1}",
                    "{\"memberId\":42}",
                    "not json"
                }) {
            respond(200, body, Duration.ZERO);
            assertThat(client().fetch(42L)).as(body).isEqualTo(MyPointResponse.unavailable());
            server.removeContext("/internal/points/");
        }
    }

    @Test
    @DisplayName("주소나 비밀값이 없으면 부르지 않고 unavailable이다")
    void notConfigured() {
        respond(200, "{\"memberId\":42,\"balance\":40}", Duration.ZERO);
        String url = "http://127.0.0.1:" + server.getAddress().getPort();

        assertThat(client("", SECRET).fetch(42L)).isEqualTo(MyPointResponse.unavailable());
        assertThat(client("not a url", SECRET).fetch(42L)).isEqualTo(MyPointResponse.unavailable());
        assertThat(client(url, "").fetch(42L)).isEqualTo(MyPointResponse.unavailable());
        assertThat(client(url, "short").fetch(42L)).isEqualTo(MyPointResponse.unavailable());
        assertThat(calls.get()).isZero();
    }

    private static void sleep(Duration delay) {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void write(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
        } catch (IOException ignored) {
            // 클라이언트가 시간 초과로 먼저 끊은 경우
        } finally {
            exchange.close();
        }
    }
}
