package com.ikae.snowthing.domain.aianswer.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties.Provider;
import com.ikae.snowthing.testsupport.FakeLlmServer;

import tools.jackson.databind.JsonNode;

class HttpLlmClientTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private static final LlmRequest REQUEST = new LlmRequest("규칙", "{\"question\":\"각도\"}", 400);

    private final FakeLlmServer server = new FakeLlmServer();

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    @DisplayName("응답의 토큰 수로 비용을 계산하고, 총합에만 든 추론 토큰도 출력 비용에 넣는다")
    void countsReasoningTokensAsOutput() {
        server.usage(FakeLlmServer.usage(1000, 50, 1200));

        LlmResult result = client(server.baseUrl(), "minimal", false).complete(REQUEST, TIMEOUT);

        assertThat(result.promptTokens()).isEqualTo(1000);
        assertThat(result.completionTokens()).isEqualTo(200);
        // 1000 x 0.30달러/100만 + 200 x 2.50달러/100만 = 0.0008달러
        assertThat(result.costMicroUsd()).isEqualTo(800);
    }

    @Test
    @DisplayName("제공자별 추론 설정만 보내고, 출력 토큰 상한을 항상 보낸다")
    void sendsProviderSpecificOptions() {
        client(server.baseUrl(), "minimal", false).complete(REQUEST, TIMEOUT);
        client(server.baseUrl(), "", true).complete(REQUEST, TIMEOUT);

        JsonNode gemini = server.requests().get(0);
        JsonNode deepseek = server.requests().get(1);
        assertThat(gemini.path("reasoning_effort").asString()).isEqualTo("minimal");
        assertThat(gemini.has("thinking")).isFalse();
        assertThat(deepseek.has("reasoning_effort")).isFalse();
        assertThat(deepseek.path("thinking").path("type").asString()).isEqualTo("disabled");
        assertThat(gemini.path("max_tokens").asInt()).isEqualTo(400);
    }

    @Test
    @DisplayName("OpenAI에는 max_completion_tokens를 보내고 temperature는 보내지 않는다")
    void sendsOpenAiFormat() {
        String openAi =
                new HttpLlmClient(
                                "primary", provider("https://api.openai.com/v1", "minimal", false))
                        .body(REQUEST);

        assertThat(openAi)
                .contains("\"max_completion_tokens\":400", "\"reasoning_effort\":\"minimal\"")
                .doesNotContain("max_tokens", "temperature");
    }

    @Test
    @DisplayName("사용량이 없는 응답은 최대 비용으로 본다")
    void missingUsageCostsMaximum() {
        server.usage(null);
        LlmClient client = client(server.baseUrl(), "minimal", false);

        assertThat(client.complete(REQUEST, TIMEOUT).costMicroUsd())
                .isEqualTo(client.maxCostMicroUsd(REQUEST));
    }

    @Test
    @DisplayName("본문을 늦게 흘려보내도 제한 시간에 끊고, 요금이 나갔을 수 있다고 본다")
    void timeoutCoversBody() {
        server.delayBody(Duration.ofSeconds(5));
        long startedAt = System.nanoTime();

        LlmException failure =
                catchThrowableOfType(
                        LlmException.class,
                        () ->
                                client(server.baseUrl(), "", false)
                                        .complete(REQUEST, Duration.ofMillis(300)));

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
                .isLessThan(Duration.ofSeconds(2));
        assertThat(failure.timedOut()).isTrue();
        assertThat(failure.maybeCharged()).isTrue();
    }

    @Test
    @DisplayName("오류 상태와 연결 실패는 요금이 나가지 않은 실패로 본다")
    void refusedCallsAreNotCharged() {
        server.status(429);
        LlmException limited =
                catchThrowableOfType(
                        LlmException.class,
                        () -> client(server.baseUrl(), "", false).complete(REQUEST, TIMEOUT));
        LlmException refused =
                catchThrowableOfType(
                        LlmException.class,
                        () ->
                                client("http://127.0.0.1:1/v1", "", false)
                                        .complete(REQUEST, TIMEOUT));

        assertThat(limited).hasMessage("status 429");
        assertThat(limited.maybeCharged()).isFalse();
        assertThat(refused.maybeCharged()).isFalse();
    }

    @Test
    @DisplayName("외부 주소는 https만 받고, 설정을 문자열로 바꿔도 키가 나오지 않는다")
    void rejectsPlainHttpAndHidesKey() {
        assertThatThrownBy(() -> client("http://llm.example.com/v1", "", false))
                .isInstanceOf(IllegalStateException.class);
        assertThat(provider("https://llm.example.com/v1", "", false).toString())
                .doesNotContain("test-key");
    }

    private static LlmClient client(String baseUrl, String effort, boolean disableThinking) {
        return new HttpLlmClient("primary", provider(baseUrl, effort, disableThinking));
    }

    private static Provider provider(String baseUrl, String effort, boolean disableThinking) {
        return new Provider(
                baseUrl, "model", "test-key", TIMEOUT, effort, disableThinking, 300_000, 2_500_000);
    }
}
