package com.ikae.snowthing.domain.point.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.point.config.PointRelayProperties;
import com.ikae.snowthing.domain.point.repository.PointOutboxRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * 포인트 릴레이 폴링 워커 (IKA-131). 1초 간격으로 돌고, 릴레이가 꺼져 있으면 DB를 건드리지 않고 끝난다. 보낼 행이 있으면 한 주기에 최대 20번까지 바로 이어서
 * 보낸다.
 *
 * <p>여러 프로세스가 같은 DB를 봐도 SKIP LOCKED와 claim_token으로 같은 행을 동시에 보내지 않는다.
 */
@Slf4j
@Component
public class PointRelayScheduler {

    private static final int MAX_POLLS_PER_TICK = 20;
    private static final int PURGE_LIMIT = 1000;
    private static final int MAX_PURGE_BATCHES = 20;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PointRelayProcessor processor;
    private final PointOutboxRepository outbox;
    private final PointRelayProperties properties;
    private final Clock clock;

    public PointRelayScheduler(
            PointRelayProcessor processor,
            PointOutboxRepository outbox,
            PointRelayProperties properties,
            Clock clock) {
        this.processor = processor;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(
            fixedDelayString = "${snowthing.point.relay.poll-interval-ms:1000}",
            initialDelayString = "${snowthing.point.relay.initial-delay-ms:10000}")
    public void poll() {
        if (!processor.enabled()) {
            return;
        }
        try {
            int polls = 0;
            while (processor.processBatch() > 0 && ++polls < MAX_POLLS_PER_TICK) {
                // 보낸 행이 있으면 바로 다음 배치를 본다.
            }
        } catch (RuntimeException failure) {
            log.warn("point relay poll failed: error={}", failure.getClass().getSimpleName());
        }
    }

    /** 보관 기간이 지난 SENT 행을 지운다. FAILED는 남긴다. 릴레이가 꺼져 있으면 돌지 않는다. */
    @Scheduled(cron = "${snowthing.point.relay.purge-cron:0 50 4 * * *}")
    public void purge() {
        if (!processor.enabled()) {
            return;
        }
        try {
            LocalDateTime before =
                    LocalDateTime.now(clock.withZone(KST)).minus(properties.retention());
            int total = 0;
            for (int batch = 0; batch < MAX_PURGE_BATCHES; batch++) {
                int deleted = outbox.purgeSent(before, PURGE_LIMIT);
                total += deleted;
                if (deleted < PURGE_LIMIT) {
                    break;
                }
            }
            if (total > 0) {
                log.info("point outbox purged: count={}", total);
            }
        } catch (RuntimeException failure) {
            log.warn("point outbox purge failed: error={}", failure.getClass().getSimpleName());
        }
    }
}
