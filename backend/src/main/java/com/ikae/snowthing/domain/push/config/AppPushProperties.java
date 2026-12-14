package com.ikae.snowthing.domain.push.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 앱 푸시(Expo Push API) 설정(IKA-149). {@code enabled}가 꺼져 있으면 발송만 멈추고 기기 등록은 그대로 받는다.
 *
 * <p>{@code accessToken}은 Expo 프로젝트에서 "향상된 푸시 보안"을 켰을 때만 필요하다. 비어 있으면 Authorization 헤더 없이 보낸다.
 */
@ConfigurationProperties(prefix = "snowthing.app-push")
public record AppPushProperties(
        boolean enabled,
        String accessToken,
        URI sendUrl,
        URI receiptsUrl,
        Duration timeout,
        int maxAttempts,
        Duration retryBackoff,
        Duration receiptDelay) {

    public AppPushProperties {
        accessToken = accessToken != null ? accessToken.trim() : "";
        sendUrl = sendUrl != null ? sendUrl : URI.create("https://exp.host/--/api/v2/push/send");
        receiptsUrl =
                receiptsUrl != null
                        ? receiptsUrl
                        : URI.create("https://exp.host/--/api/v2/push/getReceipts");
        timeout = timeout != null ? timeout : Duration.ofSeconds(10);
        maxAttempts = maxAttempts > 0 ? maxAttempts : 3;
        retryBackoff = retryBackoff != null ? retryBackoff : Duration.ofSeconds(1);
        receiptDelay = receiptDelay != null ? receiptDelay : Duration.ofMinutes(15);
    }
}
