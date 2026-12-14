package com.ikae.snowthing.global.notification;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/** Discord 웹훅 설정. 웹훅 URL이 비어 있으면 그 채널 알림은 꺼진다. */
@ConfigurationProperties(prefix = "snowthing.discord")
public record DiscordProperties(
        String alertWebhook,
        String eventWebhook,
        String columnWebhook,
        String inquiryWebhook,
        String linkBaseUrl,
        Duration timeout) {

    @ConstructorBinding
    public DiscordProperties {
        alertWebhook = alertWebhook != null ? alertWebhook.trim() : "";
        eventWebhook = eventWebhook != null ? eventWebhook.trim() : "";
        columnWebhook = columnWebhook != null ? columnWebhook.trim() : "";
        inquiryWebhook = inquiryWebhook != null ? inquiryWebhook.trim() : "";
        linkBaseUrl = linkBaseUrl != null ? linkBaseUrl.trim() : "";
        timeout = timeout != null ? timeout : Duration.ofSeconds(3);
    }

    public DiscordProperties(String alertWebhook, String eventWebhook, Duration timeout) {
        this(alertWebhook, eventWebhook, "", timeout);
    }

    public DiscordProperties(
            String alertWebhook, String eventWebhook, String columnWebhook, Duration timeout) {
        this(alertWebhook, eventWebhook, columnWebhook, "", "", timeout);
    }
}
