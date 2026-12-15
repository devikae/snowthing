package com.ikae.snowthing.domain.point.lookup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.point.lookup.PointRankingClient.RankingBody;
import com.sun.net.httpserver.HttpServer;

/** 포인트 서비스 주간 랭킹 호출 (IKA-232). 포인트 서비스 대신 이 테스트가 띄운 로컬 서버를 부른다. */
class PointRankingClientTest {

    private static final String SECRET = "ika-232-backend-test-secret-0123456789abc";
    private static final String BODY =
            "{\"weekStart\":\"2026-12-14\",\"weekEnd\":\"2026-12-20\",\"source\":\"redis\","
                    + "\"entries\":[{\"rank\":1,\"memberId\":7,\"points\":30}],"
                    + "\"member\":{\"rank\":null,\"memberId\":8,\"points\":0}}";

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> query = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private PointRankingClient client(String secret) {
        PointLookupProperties properties =
                new PointLookupProperties(
                        "http://127.0.0.1:" + server.getAddress().getPort(), secret);
        return new PointRankingClient(
                properties, new PointServiceTokenIssuer(properties, new ObjectMapper()));
    }

    private void respond(int status, String body) {
        server.createContext(
                "/internal/rankings/weekly",
                exchange -> {
                    calls.incrementAndGet();
                    authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    query.set(exchange.getRequestURI().getQuery());
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
    }

    @Test
    @DisplayName("성공: 랭킹 범위 토큰을 붙이고 limit, memberId, weekStart를 넘긴다")
    void success() {
        respond(200, BODY);

        Optional<RankingBody> body = client(SECRET).fetch(20, 8L, LocalDate.of(2026, 12, 14));

        assertThat(body).isPresent();
        assertThat(body.get().source()).isEqualTo("redis");
        assertThat(body.get().entries()).hasSize(1);
        assertThat(body.get().member().rank()).isNull();
        assertThat(query.get()).isEqualTo("limit=20&memberId=8&weekStart=2026-12-14");
        String payload =
                new String(
                        Base64.getUrlDecoder()
                                .decode(authorization.get().substring(7).split("\\.")[1]),
                        StandardCharsets.UTF_8);
        assertThat(payload)
                .contains("\"sub\":\"rankings\"")
                .contains("\"scopes\":[\"rankings:read\"]");
    }

    @Test
    @DisplayName("401, 5xx, 이상한 본문은 모두 예외 없이 빈 값이고 한 번만 부른다")
    void failuresBecomeEmpty() {
        respond(401, "{}");
        assertThat(client(SECRET).fetch(20, null, null)).isEmpty();
        assertThat(calls.get()).isEqualTo(1);
        assertThat(query.get()).isEqualTo("limit=20");

        server.removeContext("/internal/rankings/weekly");
        respond(200, "{\"weekStart\":\"2026-12-14\"}");
        assertThat(client(SECRET).fetch(20, null, null)).isEmpty();

        server.removeContext("/internal/rankings/weekly");
        respond(503, "oops");
        assertThat(client(SECRET).fetch(20, null, null)).isEmpty();
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test
    @DisplayName("비밀값이 없으면 부르지 않고 빈 값이다")
    void noSecret() {
        respond(200, BODY);
        assertThat(client("").fetch(20, null, null)).isEmpty();
        assertThat(calls.get()).isZero();
    }
}
