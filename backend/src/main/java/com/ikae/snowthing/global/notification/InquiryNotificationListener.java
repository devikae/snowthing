package com.ikae.snowthing.global.notification;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ikae.snowthing.domain.post.event.InquiryCreatedEvent;

/** 커밋된 1:1 문의만 문의 채널로 알린다(IKA-154). 본문은 비공개 내용이라 넣지 않고 제목과 글 링크만 보낸다. */
@Component
public class InquiryNotificationListener {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final DiscordNotifier notifier;
    private final DiscordProperties properties;
    private final Clock clock;

    @Autowired
    public InquiryNotificationListener(DiscordNotifier notifier, DiscordProperties properties) {
        this(notifier, properties, Clock.systemUTC());
    }

    InquiryNotificationListener(
            DiscordNotifier notifier, DiscordProperties properties, Clock clock) {
        this.notifier = notifier;
        this.properties = properties;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onInquiryCreated(InquiryCreatedEvent event) {
        notifier.inquiry(
                "📮 1:1 문의 "
                        + ZonedDateTime.now(clock).withZoneSameInstant(KST).format(TIME)
                        + "\n닉네임: "
                        + event.nickname()
                        + "\n제목: "
                        + event.title()
                        + "\n"
                        + link(event.publicId()));
    }

    private String link(String publicId) {
        String base = properties.linkBaseUrl().replaceAll("/+$", "");
        return base + "/posts/" + publicId;
    }
}
