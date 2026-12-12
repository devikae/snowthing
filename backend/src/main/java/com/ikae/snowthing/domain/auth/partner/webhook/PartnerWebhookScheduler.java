package com.ikae.snowthing.domain.auth.partner.webhook;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.auth.partner.repository.PartnerWebhookOutboxRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * 파트너 알림 폴링 워커. 5초 간격으로 돈다. 여러 프로세스가 같은 DB를 봐도 SKIP LOCKED와 claim_token으로 같은 행을 동시에 보내지 않는다. {@code
 * snowthing.auth.partner.webhook.enabled=false}면 돌지 않는다(테스트는 처리기를 직접 부른다).
 */
@Slf4j
@Component
public class PartnerWebhookScheduler {

    private static final int MAX_POLLS_PER_TICK = 10;
    private static final Duration RETENTION = Duration.ofDays(30);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PartnerWebhookProcessor processor;
    private final PartnerWebhookOutboxRepository outbox;
    private final Clock clock;
    private final boolean enabled;

    public PartnerWebhookScheduler(
            PartnerWebhookProcessor processor,
            PartnerWebhookOutboxRepository outbox,
            Clock clock,
            @Value("${snowthing.auth.partner.webhook.enabled:true}") boolean enabled) {
        this.processor = processor;
        this.outbox = outbox;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(
            fixedDelayString = "${snowthing.auth.partner.webhook.poll-interval-ms:5000}",
            initialDelayString = "${snowthing.auth.partner.webhook.initial-delay-ms:15000}")
    public void poll() {
        if (!enabled) {
            return;
        }
        try {
            int polls = 0;
            while (processor.processBatch() > 0 && ++polls < MAX_POLLS_PER_TICK) {
                // 보낸 행이 있으면 바로 다음 배치를 본다.
            }
        } catch (RuntimeException failure) {
            log.warn("partner webhook poll failed: error={}", failure.getClass().getSimpleName());
        }
    }

    /** 30일 지난 SENT 행을 지운다. FAILED는 남긴다. */
    @Scheduled(cron = "${snowthing.auth.partner.webhook.purge-cron:0 55 4 * * *}")
    public void purge() {
        if (!enabled) {
            return;
        }
        try {
            int deleted =
                    outbox.purgeSent(LocalDateTime.now(clock.withZone(KST)).minus(RETENTION), 1000);
            if (deleted > 0) {
                log.info("partner webhook outbox purged: count={}", deleted);
            }
        } catch (RuntimeException failure) {
            log.warn("partner webhook purge failed: error={}", failure.getClass().getSimpleName());
        }
    }
}
