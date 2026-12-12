package com.ikae.snowthing.domain.push.service;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.push.config.AppPushProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Expo Push API로 메시지를 보내고 결과(ticket, receipt)를 읽는다.
 *
 * <ul>
 *   <li>한 요청에 메시지 100개까지 묶는다(Expo 한도).
 *   <li>연결 실패, 429, 5xx는 {@code maxAttempts}번까지 간격을 두 배로 늘려 다시 보낸다. 그 밖의 4xx는 다시 보내도 같으므로 바로 포기한다.
 *   <li>ticket이나 receipt가 {@code DeviceNotRegistered}면 그 토큰을 지울 대상으로 돌려준다. 앱이 지워졌거나 토큰이 바뀐 기기다.
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpoPushSender {

    static final int SEND_BATCH = 100;
    static final int RECEIPT_BATCH = 1000;
    static final String DEVICE_NOT_REGISTERED = "DeviceNotRegistered";

    private final ExpoPushClient client;
    private final AppPushProperties properties;
    private final ObjectMapper objectMapper;

    /** 기기 하나로 가는 메시지. {@code data.url}은 앱이 알림을 눌렀을 때 웹뷰에서 열 경로다. */
    public record Message(String to, String title, String body, Map<String, String> data) {}

    /**
     * @param delivered Expo가 받아 준 토큰
     * @param unregistered 더는 없는 기기라 지울 토큰
     * @param tickets receipt를 확인할 ticket ID와 그 토큰
     */
    public record SendResult(
            Set<String> delivered, Set<String> unregistered, Map<String, String> tickets) {}

    public SendResult send(List<Message> messages) {
        Set<String> delivered = new LinkedHashSet<>();
        Set<String> unregistered = new LinkedHashSet<>();
        Map<String, String> tickets = new LinkedHashMap<>();
        for (int from = 0; from < messages.size(); from += SEND_BATCH) {
            List<Message> chunk =
                    messages.subList(from, Math.min(from + SEND_BATCH, messages.size()));
            JsonNode response = postWithRetry(properties.sendUrl(), toJson(chunk));
            if (response == null) {
                continue;
            }
            JsonNode data = response.path("data");
            for (int i = 0; i < chunk.size() && i < data.size(); i++) {
                String token = chunk.get(i).to();
                JsonNode ticket = data.get(i);
                if ("ok".equals(ticket.path("status").asText())) {
                    delivered.add(token);
                    String id = ticket.path("id").asText();
                    if (!id.isEmpty()) {
                        tickets.put(id, token);
                    }
                } else if (isDeviceNotRegistered(ticket)) {
                    unregistered.add(token);
                } else {
                    log.warn("앱 푸시 ticket 오류 error={}", errorOf(ticket));
                }
            }
        }
        return new SendResult(delivered, unregistered, tickets);
    }

    /** ticket ID별 receipt를 읽어 {@code DeviceNotRegistered}인 토큰을 돌려준다. 아직 receipt가 없는 ID는 건너뛴다. */
    public Set<String> unregisteredFromReceipts(Map<String, String> tickets) {
        Set<String> unregistered = new LinkedHashSet<>();
        List<String> ids = new ArrayList<>(tickets.keySet());
        for (int from = 0; from < ids.size(); from += RECEIPT_BATCH) {
            List<String> chunk = ids.subList(from, Math.min(from + RECEIPT_BATCH, ids.size()));
            JsonNode response =
                    postWithRetry(
                            properties.receiptsUrl(),
                            objectMapper.writeValueAsString(Map.of("ids", chunk)));
            if (response == null) {
                continue;
            }
            JsonNode data = response.path("data");
            for (String id : chunk) {
                JsonNode receipt = data.path(id);
                if (receipt.isMissingNode() || "ok".equals(receipt.path("status").asText())) {
                    continue;
                }
                if (isDeviceNotRegistered(receipt)) {
                    unregistered.add(tickets.get(id));
                } else {
                    log.warn("앱 푸시 receipt 오류 error={}", errorOf(receipt));
                }
            }
        }
        return unregistered;
    }

    private String toJson(List<Message> chunk) {
        List<Map<String, Object>> body = new ArrayList<>(chunk.size());
        for (Message message : chunk) {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("to", message.to());
            json.put("title", message.title());
            json.put("body", message.body());
            json.put("data", message.data());
            json.put("sound", "default");
            json.put("priority", "high");
            body.add(json);
        }
        return objectMapper.writeValueAsString(body);
    }

    /** 성공(2xx)이면 응답 본문을, 끝내 실패하면 null을 돌려준다. */
    private JsonNode postWithRetry(URI uri, String json) {
        long backoff = properties.retryBackoff().toMillis();
        for (int attempt = 1; ; attempt++) {
            String failure;
            boolean retryable;
            try {
                ExpoPushClient.Response response = client.post(uri, json);
                if (response.status() >= 200 && response.status() < 300) {
                    return objectMapper.readTree(response.body());
                }
                failure = "status=" + response.status();
                retryable = response.status() == 429 || response.status() >= 500;
            } catch (IOException e) {
                failure = "cause=" + e.getClass().getSimpleName();
                retryable = true;
            } catch (JacksonException e) {
                log.warn("앱 푸시 응답을 읽지 못했습니다 path={}", uri.getPath());
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            if (!retryable || attempt >= properties.maxAttempts()) {
                log.warn("앱 푸시 요청 실패 path={} attempts={} {}", uri.getPath(), attempt, failure);
                return null;
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            backoff *= 2;
        }
    }

    private static boolean isDeviceNotRegistered(JsonNode result) {
        return DEVICE_NOT_REGISTERED.equals(result.path("details").path("error").asText());
    }

    private static String errorOf(JsonNode result) {
        String error = result.path("details").path("error").asText();
        return error.isEmpty() ? result.path("message").asText() : error;
    }
}
