package com.ikae.snowthing.domain.push.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.push.config.AppPushProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class ExpoPushSenderTest {

    private static final URI SEND = URI.create("https://exp.test/send");
    private static final URI RECEIPTS = URI.create("https://exp.test/receipts");

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final FakeClient client = new FakeClient();
    private final ExpoPushSender sender =
            new ExpoPushSender(
                    client,
                    new AppPushProperties(
                            true, "", SEND, RECEIPTS, null, 3, Duration.ofMillis(1), null),
                    objectMapper);

    @Test
    @DisplayName("250건은 100, 100, 50건 세 요청으로 나눠 보낸다")
    void sendsInBatchesOfHundred() {
        client.answer = this::allOk;

        ExpoPushSender.SendResult result = sender.send(messages(250));

        assertThat(client.requests).hasSize(3);
        assertThat(client.requests).extracting(r -> r.body().size()).containsExactly(100, 100, 50);
        assertThat(result.delivered()).hasSize(250);
        assertThat(result.tickets()).hasSize(250);
    }

    @Test
    @DisplayName("본문은 to, title, body, data.url을 담는다")
    void messageShape() {
        client.answer = this::allOk;

        sender.send(
                List.of(
                        new ExpoPushSender.Message(
                                "ExponentPushToken[a]", "눈팅", "새 쪽지", Map.of("url", "/m/1"))));

        JsonNode message = client.requests.getFirst().body().get(0);
        assertThat(message.path("to").asText()).isEqualTo("ExponentPushToken[a]");
        assertThat(message.path("title").asText()).isEqualTo("눈팅");
        assertThat(message.path("body").asText()).isEqualTo("새 쪽지");
        assertThat(message.path("data").path("url").asText()).isEqualTo("/m/1");
    }

    @Test
    @DisplayName("ticket이 DeviceNotRegistered면 지울 토큰으로, 그 밖의 오류는 무시한다")
    void deviceNotRegisteredTicket() {
        client.answer =
                body ->
                        new ExpoPushClient.Response(
                                200,
                                """
                                {"data":[
                                  {"status":"ok","id":"t0"},
                                  {"status":"error","message":"gone","details":{"error":"DeviceNotRegistered"}},
                                  {"status":"error","message":"slow","details":{"error":"MessageRateExceeded"}}
                                ]}""");

        ExpoPushSender.SendResult result = sender.send(messages(3));

        assertThat(result.delivered()).containsExactly(token(0));
        assertThat(result.unregistered()).containsExactly(token(1));
        assertThat(result.tickets()).containsExactly(Map.entry("t0", token(0)));
    }

    @Test
    @DisplayName("503과 연결 실패는 다시 보내고 세 번째에 성공한다")
    void retriesTransientFailures() {
        Deque<Object> script = new ArrayDeque<>();
        script.add(new ExpoPushClient.Response(503, ""));
        script.add(new IOException("reset"));
        client.scripted = script;
        client.answer = this::allOk;

        ExpoPushSender.SendResult result = sender.send(messages(1));

        assertThat(client.requests).hasSize(3);
        assertThat(result.delivered()).containsExactly(token(0));
    }

    @Test
    @DisplayName("429가 계속되면 세 번까지만 보내고 토큰은 그대로 둔다")
    void stopsAfterMaxAttempts() {
        client.answer = body -> new ExpoPushClient.Response(429, "");

        ExpoPushSender.SendResult result = sender.send(messages(1));

        assertThat(client.requests).hasSize(3);
        assertThat(result.delivered()).isEmpty();
        assertThat(result.unregistered()).isEmpty();
    }

    @Test
    @DisplayName("400은 다시 보내도 같으므로 한 번만 보낸다")
    void doesNotRetryClientError() {
        client.answer = body -> new ExpoPushClient.Response(400, "{\"errors\":[]}");

        sender.send(messages(1));

        assertThat(client.requests).hasSize(1);
    }

    @Test
    @DisplayName("receipt가 DeviceNotRegistered인 ticket의 토큰을 돌려준다. receipt가 아직 없으면 건너뛴다")
    void receipts() {
        client.answer =
                body ->
                        new ExpoPushClient.Response(
                                200,
                                """
                                {"data":{
                                  "t0":{"status":"ok"},
                                  "t1":{"status":"error","details":{"error":"DeviceNotRegistered"}}
                                }}""");

        var unregistered =
                sender.unregisteredFromReceipts(
                        Map.of("t0", token(0), "t1", token(1), "t2", token(2)));

        assertThat(unregistered).containsExactly(token(1));
        assertThat(client.requests.getFirst().uri()).isEqualTo(RECEIPTS);
        assertThat(client.requests.getFirst().body().path("ids")).hasSize(3);
    }

    private ExpoPushClient.Response allOk(JsonNode body) {
        StringBuilder data = new StringBuilder("{\"data\":[");
        for (int i = 0; i < body.size(); i++) {
            data.append(i == 0 ? "" : ",")
                    .append("{\"status\":\"ok\",\"id\":\"")
                    .append(body.get(i).path("to").asText())
                    .append("\"}");
        }
        return new ExpoPushClient.Response(200, data.append("]}").toString());
    }

    private static List<ExpoPushSender.Message> messages(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> new ExpoPushSender.Message(token(i), "눈팅", "본문", Map.of("url", "/")))
                .toList();
    }

    private static String token(int i) {
        return "ExponentPushToken[t" + i + "]";
    }

    private record Request(URI uri, JsonNode body) {}

    private interface Answer {
        ExpoPushClient.Response apply(JsonNode body) throws IOException;
    }

    private final class FakeClient implements ExpoPushClient {
        final List<Request> requests = new ArrayList<>();
        Deque<Object> scripted = new ArrayDeque<>();
        Answer answer;

        @Override
        public Response post(URI uri, String json) throws IOException {
            JsonNode body = objectMapper.readTree(json);
            requests.add(new Request(uri, body));
            Object next = scripted.poll();
            if (next instanceof IOException e) {
                throw e;
            }
            if (next instanceof Response response) {
                return response;
            }
            return answer.apply(body);
        }
    }
}
