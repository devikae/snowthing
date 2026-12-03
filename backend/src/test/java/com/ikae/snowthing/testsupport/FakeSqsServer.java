package com.ikae.snowthing.testsupport;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 릴레이 실패 주입용 가짜 SQS (IKA-131, 설계 D-5). SendMessageBatch 하나만 AWS JSON 프로토콜로 흉내 낸다. 큐 동작(가시성 제한,
 * DLQ)은 흉내 내지 않는다. 그건 ElasticMQ로 확인한다.
 *
 * <ul>
 *   <li>ACCEPT: 모든 항목을 받고 Successful로 돌려준다. 항목별 실패를 정해 두면 그 항목만 Failed로 돌려준다
 *   <li>SERVER_ERROR: 500 InternalError. 아무것도 받지 않는다
 *   <li>ACCEPT_THEN_HANG: 모든 항목을 받은 뒤 응답 없이 기다리다 끊는다. 앱은 시간 초과로 보지만 큐에는 들어갔다
 * </ul>
 */
public final class FakeSqsServer implements AutoCloseable {

    public enum Mode {
        ACCEPT,
        SERVER_ERROR,
        ACCEPT_THEN_HANG
    }

    /** 항목 하나를 Failed로 돌려줄 때의 값. */
    public record EntryFailure(boolean senderFault, String code) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger acceptedMessages = new AtomicInteger();
    private final List<String> acceptedBodies = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, EntryFailure> failuresByEventId = new ConcurrentHashMap<>();
    private volatile Mode mode = Mode.ACCEPT;
    private volatile Duration hang = Duration.ofSeconds(3);
    private volatile Duration acceptDelay = Duration.ZERO;

    public FakeSqsServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        server.createContext("/", this::handle);
        server.setExecutor(executor);
        server.start();
    }

    public String endpoint() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public String queueUrl() {
        return endpoint() + "/000000000000/fake-point-events";
    }

    public void reset(Mode newMode) {
        mode = newMode;
        acceptDelay = Duration.ZERO;
        requests.set(0);
        acceptedMessages.set(0);
        acceptedBodies.clear();
        failuresByEventId.clear();
    }

    /** 이 eventId를 담은 항목은 Failed로 돌려준다. */
    public void failEntry(String eventId, boolean senderFault, String code) {
        failuresByEventId.put(eventId, new EntryFailure(senderFault, code));
    }

    /** ACCEPT 응답 전에 기다릴 시간. 두 워커의 전송 구간을 겹치게 만들 때 쓴다. */
    public void acceptDelay(Duration delay) {
        acceptDelay = delay;
    }

    public void hang(Duration duration) {
        hang = duration;
    }

    public int requests() {
        return requests.get();
    }

    public int acceptedMessages() {
        return acceptedMessages.get();
    }

    public List<String> acceptedBodies() {
        synchronized (acceptedBodies) {
            return List.copyOf(acceptedBodies);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body;
        try (InputStream in = exchange.getRequestBody()) {
            body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        requests.incrementAndGet();
        String target = exchange.getRequestHeaders().getFirst("X-Amz-Target");
        if (target == null || !target.endsWith("SendMessageBatch")) {
            respond(exchange, 400, error("UnsupportedOperation", "only SendMessageBatch"));
            return;
        }
        Mode current = mode;
        try {
            switch (current) {
                case SERVER_ERROR -> respond(exchange, 500, error("InternalError", "boom"));
                case ACCEPT -> {
                    sleep(acceptDelay);
                    respond(exchange, 200, acceptBatch(body));
                }
                case ACCEPT_THEN_HANG -> {
                    acceptBatch(body);
                    sleep(hang);
                    exchange.close();
                }
            }
        } catch (RuntimeException failure) {
            exchange.close();
        }
    }

    /** 실패로 정하지 않은 항목은 모두 받는다. 받은 본문을 기록하고 응답 JSON을 만든다. */
    private String acceptBatch(String requestBody) {
        JsonNode request = JSON.readTree(requestBody);
        List<Map<String, Object>> successful = new ArrayList<>();
        List<Map<String, Object>> failed = new ArrayList<>();
        for (JsonNode entry : request.get("Entries")) {
            String id = entry.get("Id").asString();
            String messageBody = entry.get("MessageBody").asString();
            String eventId = JSON.readTree(messageBody).get("eventId").asString();
            EntryFailure failure = failuresByEventId.get(eventId);
            if (failure != null) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("Id", id);
                item.put("SenderFault", failure.senderFault());
                item.put("Code", failure.code());
                item.put("Message", "fake failure");
                failed.add(item);
                continue;
            }
            int n = acceptedMessages.incrementAndGet();
            acceptedBodies.add(messageBody);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("Id", id);
            item.put("MessageId", "fake-" + n);
            item.put("MD5OfMessageBody", md5(messageBody));
            successful.add(item);
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("Successful", successful);
        response.put("Failed", failed);
        return JSON.writeValueAsString(response);
    }

    private static String error(String type, String message) {
        return "{\"__type\":\"com.amazonaws.sqs#" + type + "\",\"message\":\"" + message + "\"}";
    }

    private static String md5(String text) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("MD5")
                                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/x-amz-json-1.0");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void sleep(Duration duration) {
        if (duration.isZero()) {
            return;
        }
        try {
            Thread.sleep(duration.toMillis());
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
