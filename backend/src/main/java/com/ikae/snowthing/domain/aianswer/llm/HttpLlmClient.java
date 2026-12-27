package com.ikae.snowthing.domain.aianswer.llm;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties.Provider;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * OpenAI 호환 {@code POST {baseUrl}/chat/completions} 호출. Gemini와 DeepSeek이 같은 형식을 받아 주소, 모델, 키만 바꿔
 * 쓴다.
 *
 * <p>{@code HttpRequest.timeout}은 응답 헤더까지만 잰다. 본문을 조금씩 흘려보내는 서버에 스레드가 묶이지 않도록 본문을 다 받을 때까지를 직접 재고,
 * 넘으면 요청을 취소한다. 리디렉션은 따라가지 않는다(키가 다른 호스트로 가지 않게).
 */
public class HttpLlmClient implements LlmClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final long MILLION = 1_000_000L;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 메시지 틀에 붙는 토큰 여유분. */
    private static final int MESSAGE_OVERHEAD_TOKENS = 32;

    private final String name;
    private final Provider provider;
    private final URI uri;
    private final HttpClient http =
            HttpClient.newBuilder()
                    .connectTimeout(CONNECT_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    public HttpLlmClient(String name, Provider provider) {
        this.name = name;
        this.provider = provider;
        String base = provider.baseUrl().strip().replaceAll("/+$", "");
        this.uri = URI.create(base + "/chat/completions");
        boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
        if (!"https".equals(uri.getScheme()) && !local) {
            throw new IllegalStateException("snowthing.ai-answer provider base-url must be https");
        }
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Duration timeout() {
        return provider.timeout();
    }

    @Override
    public LlmResult complete(LlmRequest request, Duration timeout) {
        HttpRequest httpRequest =
                HttpRequest.newBuilder(uri)
                        .header("Authorization", "Bearer " + provider.apiKey().strip())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body(request)))
                        .build();
        CompletableFuture<HttpResponse<String>> pending =
                http.sendAsync(httpRequest, BodyHandlers.ofString(StandardCharsets.UTF_8));
        HttpResponse<String> response;
        try {
            response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            pending.cancel(true);
            throw LlmException.timeout();
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new LlmException("interrupted", true);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            boolean notSent =
                    cause instanceof ConnectException
                            || cause instanceof HttpConnectTimeoutException;
            throw new LlmException(cause.getClass().getSimpleName(), !notSent);
        }
        if (response.statusCode() != 200) {
            throw new LlmException("status " + response.statusCode(), false);
        }
        return parse(request, response.body());
    }

    private String body(LlmRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", provider.model());
        body.put(
                "messages",
                List.of(
                        Map.of("role", "system", "content", request.system()),
                        Map.of("role", "user", "content", request.user())));
        body.put("max_tokens", request.maxOutputTokens());
        body.put("temperature", 0);
        if (provider.reasoningEffort() != null && !provider.reasoningEffort().isBlank()) {
            body.put("reasoning_effort", provider.reasoningEffort().strip());
        }
        if (provider.disableThinking()) {
            body.put("thinking", Map.of("type", "disabled"));
        }
        return JSON.writeValueAsString(body);
    }

    private LlmResult parse(LlmRequest request, String responseBody) {
        JsonNode root;
        try {
            root = JSON.readTree(responseBody);
        } catch (JacksonException e) {
            throw new LlmException("response is not json", true);
        }
        JsonNode content = root.path("choices").path(0).path("message").path("content");
        if (!content.isString() || content.asString().isBlank()) {
            throw new LlmException("response has no content", true);
        }
        JsonNode usage = root.path("usage");
        if (!usage.path("prompt_tokens").isIntegralNumber()) {
            return new LlmResult(name, content.asString(), 0, 0, maxCostMicroUsd(request));
        }
        long prompt = usage.path("prompt_tokens").asLong();
        // 추론 토큰을 completion_tokens에서 빼고 total_tokens에만 넣는 제공자가 있어 큰 쪽을 쓴다.
        long completion =
                Math.max(
                        usage.path("completion_tokens").asLong(0),
                        usage.path("total_tokens").asLong(0) - prompt);
        return new LlmResult(
                name, content.asString(), prompt, completion, cost(prompt, completion));
    }

    /** 토큰 하나는 적어도 1바이트라서 UTF-8 바이트 수가 입력 토큰 수의 상한이다. */
    @Override
    public long maxCostMicroUsd(LlmRequest request) {
        long inputTokens =
                (long) request.system().getBytes(StandardCharsets.UTF_8).length
                        + request.user().getBytes(StandardCharsets.UTF_8).length
                        + MESSAGE_OVERHEAD_TOKENS;
        return cost(inputTokens, request.maxOutputTokens());
    }

    private long cost(long inputTokens, long outputTokens) {
        long raw =
                inputTokens * provider.inputMicroUsdPerMillion()
                        + outputTokens * provider.outputMicroUsdPerMillion();
        return Math.ceilDiv(raw, MILLION);
    }
}
