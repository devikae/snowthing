package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.service.MemberService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * LLM이 10초 멈춘 동안 AI 질문 50건이 동시에 와도 게시판이 정상인지 실제 Tomcat으로 잰다 (IKA-236). 결과는
 * build/ai-answer-isolation.md.
 *
 * <p>운영 Tomcat은 스레드가 200개라 50건으로는 다 차지 않는다. 고갈을 재현하려고 스레드를 20개로 줄였다. 개선 전 방식(요청 스레드에서 LLM을 기다림)은 이
 * 파일의 시험용 컨트롤러에만 있다.
 */
@Tag("benchmark")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "server.tomcat.threads.max=20",
            // 운영과 같은 값. 켜져 있으면 LLM을 기다리는 동안 요청마다 DB 연결을 붙잡아 게시판도 멈춘다.
            "spring.jpa.open-in-view=false",
            "spring.datasource.hikari.maximum-pool-size=20",
            "snowthing.ai-answer.enabled=true",
            "snowthing.ai-answer.admin-only=false",
            // 의미 검색 경로도 함께 돈다. 벡터는 외부 호출 없는 해시 제공자가 만든다.
            "snowthing.search.semantic.enabled=true",
            "snowthing.search.semantic.provider=hashing",
            "snowthing.ai-answer.member-daily-limit=100000",
            "snowthing.ai-answer.daily-budget-micro-usd=1000000000"
        })
@Import(AiAnswerIsolationBenchmarkTest.BlockingBaseline.class)
class AiAnswerIsolationBenchmarkTest extends AiAnswerTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path REPORT = Path.of("build", "ai-answer-isolation.md");
    private static final int AI_REQUESTS = 50;
    private static final int READERS = 10;
    private static final Duration LLM_DELAY = Duration.ofSeconds(10);
    private static final Duration CLIENT_TIMEOUT = Duration.ofSeconds(60);

    @LocalServerPort private int port;
    @Autowired private MemberService memberService;

    private final HttpClient http =
            HttpClient.newBuilder().executor(Executors.newCachedThreadPool()).build();
    private String cookies;
    private String csrf;

    /** 개선 전: 요청 스레드가 LLM 응답을 끝까지 기다린다. */
    @TestConfiguration
    static class BlockingBaseline {

        @RestController
        static class BlockingController {

            private final HttpClient http = HttpClient.newHttpClient();

            @GetMapping("/api/v1/test/ai-blocking")
            String ask(@RequestParam String q) throws IOException, InterruptedException {
                String body =
                        JSON.writeValueAsString(
                                Map.of(
                                        "messages",
                                        List.of(
                                                Map.of("role", "system", "content", "s"),
                                                Map.of(
                                                        "role",
                                                        "user",
                                                        "content",
                                                        JSON.writeValueAsString(
                                                                Map.of("question", q))))));
                return http.send(
                                HttpRequest.newBuilder(
                                                URI.create(PRIMARY.baseUrl() + "/chat/completions"))
                                        .POST(HttpRequest.BodyPublishers.ofString(body))
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body();
            }
        }
    }

    private record Stat(int count, int failed, long p50, long p95, long max) {
        static Stat of(List<Long> millis, int failed) {
            List<Long> sorted = new ArrayList<>(millis);
            Collections.sort(sorted);
            return new Stat(
                    sorted.size(), failed, at(sorted, 0.5), at(sorted, 0.95), sorted.getLast());
        }

        private static long at(List<Long> sorted, double quantile) {
            return sorted.get((int) Math.ceil(sorted.size() * quantile) - 1);
        }

        String row(String name) {
            return "| %s | %d | %d | %d | %d | %d |%n"
                    .formatted(name, count, failed, p50, p95, max);
        }
    }

    private record Phase(Stat board, Stat ai, Map<String, Integer> outcomes) {}

    @Test
    @DisplayName("LLM 10초 지연과 동시 질문 50건에서도 게시판 응답이 유지된다")
    void boardSurvivesSlowLlm() throws Exception {
        login();
        for (int i = 0; i < 5; i++) {
            writePost(writer, "바인딩 각도 질문 " + i, "바인딩 각도는 전경 15도에서 시작합니다. " + i);
        }
        index();
        measureBoard(Duration.ofSeconds(2), READERS); // 예열

        Stat idle = Stat.of(measureBoard(Duration.ofSeconds(5), READERS), 0);
        PRIMARY.delay(LLM_DELAY);
        SECONDARY.delay(LLM_DELAY);
        Phase before = phase(i -> get("/api/v1/test/ai-blocking?q=" + i));
        Thread.sleep(1_000);
        Phase after = phase(i -> ask("바인딩 각도 질문 " + i));

        String report =
                "# 장애 격리 측정\n\n- Tomcat 스레드 20개, AI 요청 "
                        + AI_REQUESTS
                        + "건 동시, 게시판 목록 조회 "
                        + READERS
                        + "명 연속, LLM 지연 10초\n\n| 구간 | 요청 | 실패 | p50 ms | p95 ms | 최대 ms |\n|---|---|---|---|---|---|\n"
                        + idle.row("게시판, AI 요청 없음")
                        + before.board().row("게시판, 개선 전")
                        + after.board().row("게시판, 개선 후")
                        + before.ai().row("AI, 개선 전")
                        + after.ai().row("AI, 개선 후")
                        + "\n개선 후 AI 응답 종류: "
                        + after.outcomes()
                        + "\n"
                        + cacheWorkload();
        Files.writeString(REPORT, report);

        assertThat(after.board().failed()).isZero();
        assertThat(after.board().max()).isLessThan(2_000);
        assertThat(after.ai().failed()).isZero();
        assertThat(after.ai().max()).isLessThan(10_000);
        assertThat(before.board().max()).isGreaterThan(5_000);
    }

    /** 서로 다른 질문 20개를 100번 묻는다. 적중률은 이 반복 비율에서 나온 값이고 실제 사용자의 값이 아니다. */
    private String cacheWorkload() throws Exception {
        PRIMARY.reset();
        PRIMARY.delay(Duration.ofMillis(800));
        redis.delete(redis.keys("snowthing:ai-answer:v*"));
        List<Long> cached = new ArrayList<>();
        List<Long> generated = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            long startedAt = System.nanoTime();
            JsonNode body = JSON.readTree(ask("바인딩 각도 질문 " + (i % 20)).join().body());
            long millis = millisSince(startedAt);
            (body.path("cached").asBoolean() ? cached : generated).add(millis);
        }
        List<Long> total = new ArrayList<>(cached);
        total.addAll(generated);
        return "\n## 캐시 (LLM 지연 800ms 고정, 질문 20개를 100번)\n\n| 구간 | 요청 | 실패 | p50 ms | p95 ms | 최대 ms |\n|---|---|---|---|---|---|\n"
                + Stat.of(generated, 0).row("LLM 호출")
                + Stat.of(cached, 0).row("캐시 적중")
                + Stat.of(total, 0).row("전체")
                + "\nLLM 호출 수: "
                + PRIMARY.calls()
                + "\n";
    }

    private Phase phase(
            java.util.function.IntFunction<CompletableFuture<HttpResponse<String>>> call)
            throws Exception {
        List<Long> aiMillis = Collections.synchronizedList(new ArrayList<>());
        Map<String, Integer> outcomes = Collections.synchronizedMap(new java.util.TreeMap<>());
        List<CompletableFuture<Void>> calls = new ArrayList<>();
        AtomicInteger aiFailures = new AtomicInteger();
        for (int i = 0; i < AI_REQUESTS; i++) {
            long startedAt = System.nanoTime();
            calls.add(
                    call.apply(i)
                            .thenAccept(
                                    response -> {
                                        aiMillis.add(millisSince(startedAt));
                                        if (response.statusCode() != 200) {
                                            aiFailures.incrementAndGet();
                                        }
                                        String reason =
                                                JSON.readTree(response.body())
                                                        .path("reason")
                                                        .asString("답변");
                                        outcomes.merge(
                                                response.statusCode() + " " + reason,
                                                1,
                                                Integer::sum);
                                    }));
        }
        Thread.sleep(300);
        List<Long> board = measureBoard(Duration.ofSeconds(9), READERS);
        int boardFailures = failures.getAndSet(0);
        CompletableFuture.allOf(calls.toArray(CompletableFuture[]::new)).join();
        return new Phase(
                Stat.of(board, boardFailures), Stat.of(aiMillis, aiFailures.get()), outcomes);
    }

    private final AtomicInteger failures = new AtomicInteger();

    private List<Long> measureBoard(Duration length, int readers) throws Exception {
        List<Long> millis = Collections.synchronizedList(new ArrayList<>());
        long until = System.nanoTime() + length.toNanos();
        try (ExecutorService pool = Executors.newFixedThreadPool(readers)) {
            for (int i = 0; i < readers; i++) {
                pool.submit(
                        () -> {
                            while (System.nanoTime() < until) {
                                long startedAt = System.nanoTime();
                                try {
                                    int status =
                                            get("/api/v1/posts?categoryCode=" + categoryCode)
                                                    .join()
                                                    .statusCode();
                                    if (status != 200) {
                                        failures.incrementAndGet();
                                    }
                                } catch (RuntimeException e) {
                                    failures.incrementAndGet();
                                }
                                millis.add(millisSince(startedAt));
                            }
                        });
            }
        }
        return millis;
    }

    private CompletableFuture<HttpResponse<String>> get(String path) {
        return http.sendAsync(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private CompletableFuture<HttpResponse<String>> ask(String question) {
        return http.sendAsync(
                request("/api/v1/ai/answers")
                        .header("Content-Type", "application/json")
                        .POST(
                                HttpRequest.BodyPublishers.ofString(
                                        JSON.writeValueAsString(Map.of("question", question))))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .timeout(CLIENT_TIMEOUT);
        if (cookies != null) {
            builder.header("Cookie", cookies).header("X-XSRF-TOKEN", csrf);
        }
        return builder;
    }

    private void login() throws Exception {
        String email = "bench-" + UUID.randomUUID().toString().substring(0, 8) + "@test.invalid";
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(email)
                        .password("Password123!")
                        .nickname("측정" + email.substring(6, 14))
                        .build());
        Member member = members.findByEmail(email).orElseThrow();
        memberIds.add(member.getId());

        HttpResponse<String> token = get("/api/v1/csrf").join();
        csrf = JSON.readTree(token.body()).path("token").asString();
        cookies = token.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
        HttpResponse<String> login =
                http.send(
                        request("/api/v1/auth/login")
                                .header("Content-Type", "application/json")
                                .POST(
                                        HttpRequest.BodyPublishers.ofString(
                                                JSON.writeValueAsString(
                                                        Map.of(
                                                                "email",
                                                                email,
                                                                "password",
                                                                "Password123!"))))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        String session =
                login.headers().allValues("Set-Cookie").stream()
                        .map(value -> value.split(";")[0])
                        .filter(value -> value.startsWith("SNOWTHING_ACCESS="))
                        .findFirst()
                        .orElseThrow();
        HttpRequest refreshed =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/csrf"))
                        .header("Cookie", session)
                        .build();
        HttpResponse<String> next = http.send(refreshed, HttpResponse.BodyHandlers.ofString());
        csrf = JSON.readTree(next.body()).path("token").asString();
        cookies =
                session
                        + "; "
                        + next.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
    }

    private static long millisSince(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }
}
