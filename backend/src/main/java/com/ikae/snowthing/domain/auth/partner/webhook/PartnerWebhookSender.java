package com.ikae.snowthing.domain.auth.partner.webhook;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.auth.partner.PartnerAuthProperties;
import com.ikae.snowthing.domain.auth.partner.PartnerWebhookSignature;

/**
 * 파트너 알림 한 건을 보낸다. 본문은 {@code {"snowthingUserId": "...", "event": "member.deleted", "connectedAt":
 * 1765000000000}}이다. connectedAt은 끊은 연결의 동의 시각(epoch 밀리초)이고 교환 응답의 connectedAt과 같은 값이다. 파트너는 자기가 가진
 * 연결의 connectedAt보다 작은 알림을 무시해, 다시 연결한 뒤 늦게 도착한 이전 해제 알림이 새 연결을 끊지 않게 한다.
 *
 * <ul>
 *   <li>{@code X-Snowthing-Timestamp}: 보낸 시각(유닉스 초). 받는 쪽은 300초보다 차이 나면 거절해 재전송을 막는다.
 *   <li>{@code X-Snowthing-Signature}: {@code sha256=} + 소문자 hex {@code HMAC-SHA256(비밀값, timestamp
 *       + "." + 본문)}.
 *   <li>{@code X-Snowthing-Event-Id}: 알림 ID(UUID). 다시 보내도 같아서 받는 쪽이 중복을 거른다.
 *   <li>{@code X-Snowthing-Event}: {@code member.deleted} 또는 {@code connection.revoked}. 받는 쪽 처리는
 *       같다(연결만 끊기).
 * </ul>
 *
 * <p>2xx면 성공이고 그 밖은 모두 다시 보낸다. 재시도마다 시각과 서명을 새로 만든다.
 */
@Component
public class PartnerWebhookSender {

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final PartnerAuthProperties properties;
    private final Clock clock;
    private final HttpClient httpClient =
            HttpClient.newBuilder()
                    .connectTimeout(CONNECT_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    public PartnerWebhookSender(PartnerAuthProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * @return 성공이면 null, 실패면 짧은 오류 코드
     */
    public String send(
            String clientId, String eventId, String eventType, String subject, long connectedAt) {
        PartnerAuthProperties.Client client = properties.clients().get(clientId);
        if (client == null || !client.webhookEnabled()) {
            return "NO_WEBHOOK";
        }
        String body = body(subject, eventType, connectedAt);
        long timestamp = clock.instant().getEpochSecond();
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(client.webhookUrl()))
                        .timeout(REQUEST_TIMEOUT)
                        .header("Content-Type", "application/json")
                        .header(PartnerWebhookSignature.TIMESTAMP_HEADER, Long.toString(timestamp))
                        .header(
                                PartnerWebhookSignature.SIGNATURE_HEADER,
                                PartnerWebhookSignature.sign(
                                        client.webhookSecret(), timestamp, body))
                        .header("X-Snowthing-Event-Id", eventId)
                        .header("X-Snowthing-Event", eventName(eventType))
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
        // HttpRequest.timeout은 헤더까지만 기다린다. 본문까지 포함해 REQUEST_TIMEOUT 안에 끝나지 않으면 취소한다.
        CompletableFuture<HttpResponse<Void>> pending =
                httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding());
        try {
            int status =
                    pending.get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).statusCode();
            return status >= 200 && status < 300 ? null : "HTTP_" + status;
        } catch (InterruptedException exception) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            return "INTERRUPTED";
        } catch (TimeoutException exception) {
            pending.cancel(true);
            return "TIMEOUT";
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            return "SEND_" + cause.getClass().getSimpleName();
        } catch (RuntimeException exception) {
            return "SEND_" + exception.getClass().getSimpleName();
        }
    }

    static String eventName(String eventType) {
        return "MEMBER_DELETED".equals(eventType) ? "member.deleted" : "connection.revoked";
    }

    /** subject는 base64url이라 JSON에서 이스케이프할 글자가 없다. */
    static String body(String subject, String eventType, long connectedAt) {
        return "{\"snowthingUserId\":\""
                + subject
                + "\",\"event\":\""
                + eventName(eventType)
                + "\",\"connectedAt\":"
                + connectedAt
                + "}";
    }
}
