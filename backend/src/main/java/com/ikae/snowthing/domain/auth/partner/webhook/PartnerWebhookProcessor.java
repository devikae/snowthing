package com.ikae.snowthing.domain.auth.partner.webhook;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.auth.partner.PartnerAuthService;
import com.ikae.snowthing.domain.auth.partner.repository.PartnerWebhookOutboxRepository;
import com.ikae.snowthing.domain.auth.partner.repository.PartnerWebhookOutboxRepository.ClaimedRow;

import lombok.extern.slf4j.Slf4j;

/**
 * partner_webhook_outbox를 파트너로 보낸다. 포인트 릴레이({@code PointRelayProcessor})의 세 구간 구조를 그대로 쓴다.
 *
 * <ol>
 *   <li>선점 트랜잭션: 보낼 때가 된 PENDING 행을 SKIP LOCKED로 잠그고 PROCESSING, claim_token, lease로 바꾼 뒤 바로 커밋한다.
 *   <li>트랜잭션 없음: 행마다 HTTP POST. 파트너가 느려도 DB 커넥션과 행 잠금을 쥐고 있지 않다.
 *   <li>결과 트랜잭션: claim_token이 맞는 행만 결과를 기록한다.
 * </ol>
 *
 * <p>실패하면 지수 백오프(30초부터 1시간까지)로 다시 보내고, {@link #MAX_ATTEMPTS}번 실패하면 FAILED로 남긴다(약 하루).
 */
@Slf4j
@Service
public class PartnerWebhookProcessor {

    static final int MAX_ATTEMPTS = 30;
    static final int BATCH_SIZE = 10;
    static final Duration LEASE = Duration.ofSeconds(120);
    static final Duration RETRY_BASE = Duration.ofSeconds(30);
    static final Duration RETRY_MAX = Duration.ofHours(1);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PartnerWebhookOutboxRepository outbox;
    private final PartnerWebhookSender sender;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PartnerWebhookProcessor(
            PartnerWebhookOutboxRepository outbox,
            PartnerWebhookSender sender,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.outbox = outbox;
        this.sender = sender;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 폴링 한 번. 선점한 행 수를 돌려준다. */
    public int processBatch() {
        return processBatch(now());
    }

    /** 테스트가 시각을 정해 부를 수 있게 연 메서드. */
    public int processBatch(LocalDateTime now) {
        int expired = tx.execute(status -> outbox.expireLeases(now));
        if (expired > 0) {
            log.warn("partner webhook lease expired, will resend: count={}", expired);
        }
        String token = UUID.randomUUID().toString();
        List<ClaimedRow> rows =
                tx.execute(status -> outbox.claim(now, token, now.plus(LEASE), BATCH_SIZE));
        if (rows.isEmpty()) {
            return 0;
        }
        for (ClaimedRow row : rows) {
            // 한 번에 선점한 행을 차례로 보내므로, 앞 행을 보내는 사이 회원이 다시 연결해 취소(SUPERSEDED)됐을 수 있다. 보내기 직전에 아직
            // 이 워커의 선점인지 다시 보고 아니면 건너뛴다.
            if (!stillOwned(row, token)) {
                log.info(
                        "partner webhook skipped, no longer claimed: client={}, eventId={}",
                        row.clientId(),
                        row.eventId());
                continue;
            }
            String error;
            try {
                error =
                        sender.send(
                                row.clientId(),
                                row.eventId(),
                                row.eventType(),
                                row.subject(),
                                PartnerAuthService.epochMillis(row.connectedAt()));
            } catch (RuntimeException failure) {
                error = "SEND_" + failure.getClass().getSimpleName();
            }
            try {
                record(row, token, error, laterOf(now(), now));
            } catch (RuntimeException failure) {
                // 결과를 못 적은 행은 lease가 끝나면 다시 보낸다. 나머지 행은 계속 보낸다.
                log.warn(
                        "partner webhook result record failed: eventId={}, error={}",
                        row.eventId(),
                        failure.getClass().getSimpleName());
            }
        }
        return rows.size();
    }

    private boolean stillOwned(ClaimedRow row, String token) {
        try {
            return Boolean.TRUE.equals(tx.execute(status -> outbox.isOwned(row.outboxId(), token)));
        } catch (RuntimeException failure) {
            // 확인하지 못하면 보내지 않는다. lease가 끝나면 다시 선점한다.
            return false;
        }
    }

    private void record(ClaimedRow row, String token, String error, LocalDateTime now) {
        int changed =
                tx.execute(
                        status -> {
                            if (error == null) {
                                return outbox.markSent(row.outboxId(), token, now);
                            }
                            if (row.attempts() >= MAX_ATTEMPTS) {
                                return outbox.markFailed(row.outboxId(), token, error, now);
                            }
                            return outbox.markRetry(
                                    row.outboxId(),
                                    token,
                                    now.plus(backoff(row.attempts())),
                                    error,
                                    now);
                        });
        if (error == null) {
            log.info("partner webhook sent: client={}, eventId={}", row.clientId(), row.eventId());
        } else if (row.attempts() >= MAX_ATTEMPTS) {
            log.warn(
                    "partner webhook gave up, marked FAILED: client={}, eventId={}, code={}",
                    row.clientId(),
                    row.eventId(),
                    error);
        } else {
            log.warn(
                    "partner webhook failed, will retry: client={}, eventId={}, attempt={},"
                            + " code={}",
                    row.clientId(),
                    row.eventId(),
                    row.attempts(),
                    error);
        }
        if (changed != 1) {
            log.warn(
                    "partner webhook result not recorded for stale claim: eventId={}",
                    row.eventId());
        }
    }

    /** equal jitter 지수 백오프. */
    static Duration backoff(int attempt) {
        long base = RETRY_BASE.toMillis();
        long cap = RETRY_MAX.toMillis();
        long exponential = Math.min(cap, base * (1L << Math.min(Math.max(attempt - 1, 0), 20)));
        return Duration.ofMillis(
                ThreadLocalRandom.current().nextLong(exponential / 2, exponential + 1));
    }

    private static LocalDateTime laterOf(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(KST)).truncatedTo(ChronoUnit.MICROS);
    }
}
