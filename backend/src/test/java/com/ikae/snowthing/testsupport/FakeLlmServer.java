package com.ikae.snowthing.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** OpenAI 호환 가짜 LLM (IKA-236). 받은 요청을 모두 남겨 무엇이 외부로 나갔는지 확인할 수 있다. */
public final class FakeLlmServer implements AutoCloseable {

    public static final String ANSWER =
            "{\"answerable\":true,\"answer\":\"가짜 답변\",\"citations\":[1]}";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private volatile Function<JsonNode, String> responder = user -> ANSWER;
    private volatile Duration delay = Duration.ZERO;
    private volatile boolean delayBody;
    private volatile int status = 200;
    private volatile Map<String, Object> usage = usage(100, 20, 120);

    public FakeLlmServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 200);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        server.createContext("/", this::handle);
        server.setExecutor(executor);
        server.start();
    }

    public static Map<String, Object> usage(int prompt, int completion, int total) {
        return Map.of(
                "prompt_tokens", prompt, "completion_tokens", completion, "total_tokens", total);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    public void reset() {
        requests.clear();
        responder = user -> ANSWER;
        delay = Duration.ZERO;
        delayBody = false;
        status = 200;
        usage = usage(100, 20, 120);
    }

    /**
     * @param newResponder 사용자 메시지 JSON(evidence, question)을 받아 LLM이 쓸 글을 돌려준다
     */
    public void respond(Function<JsonNode, String> newResponder) {
        responder = newResponder;
    }

    public void status(int newStatus) {
        status = newStatus;
    }

    public void delay(Duration newDelay) {
        delay = newDelay;
    }

    /** 응답 헤더는 바로 주고 본문만 늦춘다. */
    public void delayBody(Duration newDelay) {
        delay = newDelay;
        delayBody = true;
    }

    public void usage(Map<String, Object> newUsage) {
        usage = newUsage;
    }

    public int calls() {
        return requests.size();
    }

    public List<JsonNode> requests() {
        return Collections.unmodifiableList(requests);
    }

    /** 지금까지 외부로 나간 글 전체. */
    public String sentText() {
        StringBuilder text = new StringBuilder();
        for (JsonNode request : requests) {
            for (JsonNode message : request.path("messages")) {
                text.append(message.path("content").asString()).append('\n');
            }
        }
        return text.toString();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange;
                InputStream in = exchange.getRequestBody()) {
            JsonNode request = JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            requests.add(request);
            if (!delayBody) {
                sleep();
            }
            byte[] body = status == 200 ? body(request) : "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body, 0, 1);
                out.flush();
                if (delayBody) {
                    sleep();
                }
                out.write(body, 1, body.length - 1);
            }
        } catch (IOException clientGone) {
            // 앱이 시간 초과로 먼저 끊은 경우다.
        }
    }

    private byte[] body(JsonNode request) {
        String user = request.path("messages").path(1).path("content").asString();
        String content = responder.apply(JSON.readTree(user));
        Map<String, Object> message = Map.of("role", "assistant", "content", content);
        Map<String, Object> choice = Map.of("index", 0, "message", message);
        Map<String, Object> response =
                usage == null
                        ? Map.of("choices", List.of(choice))
                        : Map.of("choices", List.of(choice), "usage", usage);
        return JSON.writeValueAsBytes(response);
    }

    private void sleep() {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
