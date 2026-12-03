package com.ikae.snowthing.domain.point.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.point.config.PointRelayProperties;
import com.ikae.snowthing.domain.point.relay.PointEventMessage;
import com.ikae.snowthing.domain.point.relay.PointEventSender;
import com.ikae.snowthing.domain.point.relay.SendOutcome;
import com.ikae.snowthing.domain.point.repository.PointOutboxRepository;
import com.ikae.snowthing.domain.point.repository.PointOutboxRepository.ClaimedRow;

import lombok.extern.slf4j.Slf4j;

/**
 * point_outbox를 SQS로 보내는 릴레이 (IKA-131, 설계 01_point_sqs.md 6장). 쪽지 메일 워커({@code DmMailProcessor})의 세
 * 구간 구조를 그대로 쓴다.
 *
 * <ol>
 *   <li>선점 트랜잭션(밀리초): 보낼 때가 된 PENDING 행을 SKIP LOCKED로 잠그고 PROCESSING, claim_token, lease로 바꾼 뒤 바로
 *       커밋한다.
 *   <li>트랜잭션 없음: SendMessageBatch 한 번. SQS가 느려도 DB 커넥션과 행 잠금을 쥐고 있지 않다.
 *   <li>결과 트랜잭션: claim_token이 맞는 행만 결과를 기록한다(CAS). 바뀐 행 수가 다르면 늦은 워커로 보고 경고만 남긴다.
 * </ol>
 *
 * <p>쪽지 메일과 반대로 결과를 모를 때(시간 초과, lease 만료) 다시 보낸다. 재시도 횟수 상한도 없다. SQS가 오래 죽어 있으면 행은 PENDING으로 남아 백오프
 * 상한마다 다시 시도하고, SQS가 살아나면 사람 손 없이 이어서 보낸다. 같은 메시지가 두 번 들어가도 소비자가 eventId로 한 번만 적립한다.
 *
 * <p>시각은 KST다. 적재({@code PointOutboxWriter})가 due_at을 KST로 쓰므로 JVM 시간대가 UTC인 CI에서도 같은 기준으로 비교한다.
 */
@Slf4j
@Service
public class PointRelayProcessor {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PointOutboxRepository outbox;
    private final PointEventSender sender;
    private final PointRelayProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PointRelayProcessor(
            PointOutboxRepository outbox,
            PointEventSender sender,
            PointRelayProperties properties,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.outbox = outbox;
        this.sender = sender;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public boolean enabled() {
        return sender.enabled();
    }

    /** 폴링 한 번. 선점한 행 수를 돌려준다. 0이면 지금 보낼 행이 없다. */
    public int processBatch() {
        return processBatch(now());
    }

    /** 테스트가 시각을 정해 부를 수 있게 연 메서드. */
    public int processBatch(LocalDateTime now) {
        if (!sender.enabled()) {
            return 0;
        }
        int expired = tx.execute(status -> outbox.expireLeases(now));
        if (expired > 0) {
            log.warn("point relay lease expired, will resend: count={}", expired);
        }
        String token = UUID.randomUUID().toString();
        List<ClaimedRow> rows =
                tx.execute(
                        status ->
                                outbox.claim(
                                        now,
                                        token,
                                        now.plus(properties.lease()),
                                        properties.batchSize()));
        if (rows.isEmpty()) {
            return 0;
        }
        List<PointEventMessage> messages = new ArrayList<>();
        for (ClaimedRow row : rows) {
            messages.add(
                    new PointEventMessage(
                            row.outboxId(),
                            row.eventId(),
                            row.eventType(),
                            row.memberId(),
                            row.commentId(),
                            row.occurredAt(),
                            row.payloadVersion()));
        }
        Map<Long, SendOutcome> outcomes;
        try {
            outcomes = sender.send(messages);
        } catch (RuntimeException failure) {
            // 발신기는 SDK 예외를 결과로 바꿔 돌려준다. 여기까지 온 예외는 본문 생성 같은 그 앞 단계의 실패라 모두 다시 시도한다.
            outcomes = new HashMap<>();
            SendOutcome retry = new SendOutcome.Retry("SEND_" + failure.getClass().getSimpleName());
            for (ClaimedRow row : rows) {
                outcomes.put(row.outboxId(), retry);
            }
        }
        LocalDateTime recordedAt = now();
        Map<Long, SendOutcome> results = outcomes;
        tx.executeWithoutResult(
                status -> record(rows, token, results, recordedAt.isAfter(now) ? recordedAt : now));
        return rows.size();
    }

    private void record(
            List<ClaimedRow> rows,
            String token,
            Map<Long, SendOutcome> outcomes,
            LocalDateTime now) {
        int changed = 0;
        List<String> sent = new ArrayList<>();
        List<String> retried = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        Map<String, Integer> retryCodes = new HashMap<>();
        Map<String, Integer> failedCodes = new HashMap<>();
        for (ClaimedRow row : rows) {
            SendOutcome outcome =
                    outcomes.getOrDefault(row.outboxId(), new SendOutcome.Retry("MISSING_RESULT"));
            if (outcome instanceof SendOutcome.Sent ok) {
                changed += outbox.markSent(row.outboxId(), token, ok.messageId(), now);
                sent.add(row.eventId());
            } else if (outcome instanceof SendOutcome.Retry retry) {
                changed +=
                        outbox.markRetry(
                                row.outboxId(),
                                token,
                                now.plus(backoff(row.attempts())),
                                retry.code(),
                                now);
                retried.add(row.eventId());
                retryCodes.merge(retry.code(), 1, Integer::sum);
            } else if (outcome instanceof SendOutcome.Rejected rejected) {
                changed += outbox.markFailed(row.outboxId(), token, rejected.code(), now);
                failed.add(row.eventId());
                failedCodes.merge(rejected.code(), 1, Integer::sum);
            }
        }
        if (!sent.isEmpty()) {
            log.info("point relay sent: count={}, eventIds={}", sent.size(), sent);
        }
        if (!retried.isEmpty()) {
            LocalDateTime oldest = outbox.oldestPendingCreatedAt();
            log.warn(
                    "point relay send failed, will retry: count={}, codes={}, eventIds={},"
                            + " oldestPendingAgeSeconds={}",
                    retried.size(),
                    retryCodes,
                    retried,
                    oldest == null ? 0 : Duration.between(oldest, now).toSeconds());
        }
        if (!failed.isEmpty()) {
            log.warn(
                    "point relay rejected by queue, marked FAILED: count={}, codes={}, eventIds={}",
                    failed.size(),
                    failedCodes,
                    failed);
        }
        if (changed != rows.size()) {
            log.warn(
                    "point relay result not recorded for stale claim: expected={}, changed={}",
                    rows.size(),
                    changed);
        }
    }

    /** 쪽지 메일과 같은 equal jitter 지수 백오프. 백오프 값의 절반에서 전체 사이를 무작위로 고른다. */
    Duration backoff(int attempt) {
        long base = properties.retryBaseDelay().toMillis();
        long cap = properties.retryMaxDelay().toMillis();
        long exponential = Math.min(cap, base * (1L << Math.min(Math.max(attempt - 1, 0), 20)));
        long jittered = ThreadLocalRandom.current().nextLong(exponential / 2, exponential + 1);
        return Duration.ofMillis(jittered);
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(KST)).truncatedTo(ChronoUnit.MICROS);
    }
}
