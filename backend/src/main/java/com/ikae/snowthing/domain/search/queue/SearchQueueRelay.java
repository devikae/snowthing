package com.ikae.snowthing.domain.search.queue;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.search.repository.SearchOutboxRepository;
import com.ikae.snowthing.domain.search.repository.SearchOutboxRepository.ClaimedEvent;

import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResultEntry;

/**
 * search_outbox의 PENDING 이벤트를 SQS로 보낸다.
 *
 * <p>보냈다고 완료로 표시하지 않는다. DONE은 소비자가 색인과 같은 트랜잭션에서 찍는다. 보낸 행은 {@code resendAfter} 뒤로 미뤄 두고, 그때까지
 * DONE이 아니면 다시 보낸다. 그래서 큐에서 메시지가 사라져도 이벤트는 남는다. 다시 보내 생긴 중복은 소비자가 DONE을 보고 버린다.
 */
@Slf4j
public class SearchQueueRelay implements AutoCloseable {

    /** SendMessageBatch 상한. */
    private static final int BATCH_SIZE = 10;

    private static final int MAX_BATCHES_PER_TICK = 20;

    private final SqsClient client;
    private final SearchQueueProperties properties;
    private final SearchOutboxRepository outbox;
    private final Clock clock;
    private final TransactionTemplate tx;

    SearchQueueRelay(
            SqsClient client,
            SearchQueueProperties properties,
            SearchOutboxRepository outbox,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.client = client;
        this.properties = properties;
        this.outbox = outbox;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(
            fixedDelayString = "${snowthing.search.indexer.poll-interval-ms:1000}",
            initialDelayString = "${snowthing.search.indexer.initial-delay-ms:10000}")
    public void poll() {
        try {
            int batches = 0;
            while (relayBatch() == BATCH_SIZE && ++batches < MAX_BATCHES_PER_TICK) {
                // 가득 찬 배치를 모두 보냈으면 더 있을 수 있다.
            }
        } catch (RuntimeException failure) {
            log.warn("search queue relay failed: error={}", failure.getClass().getSimpleName());
        }
    }

    /** 보낸 건수를 돌려준다. */
    public int relayBatch() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<ClaimedEvent> events =
                tx.execute(status -> outbox.claim(now, now.plus(properties.lease()), BATCH_SIZE));
        if (events.isEmpty()) {
            return 0;
        }
        Set<String> sent = new HashSet<>();
        try {
            client
                    .sendMessageBatch(
                            request ->
                                    request.queueUrl(properties.queueUrl())
                                            .entries(
                                                    events.stream()
                                                            .map(SearchQueueRelay::entry)
                                                            .toList()))
                    .successful()
                    .stream()
                    .map(SendMessageBatchResultEntry::id)
                    .forEach(sent::add);
        } catch (SdkException failure) {
            // 시간 초과라면 실제로는 들어갔을 수 있다. 다시 보내도 소비자가 중복을 버린다.
            log.warn(
                    "search queue send failed: count={}, error={}",
                    events.size(),
                    failure.getClass().getSimpleName());
        }
        LocalDateTime after = LocalDateTime.now(clock);
        tx.executeWithoutResult(
                status -> {
                    for (ClaimedEvent event : events) {
                        boolean ok = sent.contains(String.valueOf(event.eventId()));
                        // 소비자가 먼저 끝냈으면 status가 PENDING이 아니라서 이 갱신은 0행이다.
                        outbox.scheduleRetry(
                                event.eventId(),
                                after.plus(ok ? properties.resendAfter() : properties.retryDelay()),
                                ok ? null : "SQS_SEND");
                    }
                });
        return sent.size();
    }

    private static SendMessageBatchRequestEntry entry(ClaimedEvent event) {
        String id = String.valueOf(event.eventId());
        return SendMessageBatchRequestEntry.builder().id(id).messageBody(id).build();
    }

    @Override
    public void close() {
        client.close();
    }
}
