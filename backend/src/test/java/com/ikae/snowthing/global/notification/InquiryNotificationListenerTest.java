package com.ikae.snowthing.global.notification;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.post.event.InquiryCreatedEvent;

class InquiryNotificationListenerTest {

    // 05:12 UTC = 14:12 KST
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-12T05:12:00Z"), ZoneOffset.UTC);
    private final DiscordNotifier notifier = mock(DiscordNotifier.class);

    @Test
    @DisplayName("문의 알림은 시각, 닉네임, 제목, 글 링크만 문의 채널로 보낸다")
    void sendsTitleAndLinkOnly() {
        listener("https://snowthing.org/")
                .onInquiryCreated(new InquiryCreatedEvent("abc123", "문의작성자", "결제 문의"));

        verify(notifier)
                .inquiry(
                        "📮 1:1 문의 14:12\n닉네임: 문의작성자\n제목: 결제 문의\n"
                                + "https://snowthing.org/posts/abc123");
    }

    private InquiryNotificationListener listener(String linkBaseUrl) {
        DiscordProperties properties =
                new DiscordProperties(
                        "",
                        "",
                        "",
                        "https://discord.test/inquiry",
                        linkBaseUrl,
                        Duration.ofSeconds(3));
        return new InquiryNotificationListener(notifier, properties, clock);
    }
}
