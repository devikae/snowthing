package com.ikae.snowthing.point.consumer;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import com.ikae.snowthing.point.account.AccrualOutcome;
import com.ikae.snowthing.point.account.AccrualRequest;
import com.ikae.snowthing.point.account.CommentAccrual;
import com.ikae.snowthing.point.account.LoginAccrual;
import com.ikae.snowthing.point.account.PointLedger;
import com.ikae.snowthing.point.consumer.PointConsumerMetrics.Outcome;

import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;

/**
 * 적립 큐 소비자 (IKA-131, 설계 01_point_sqs.md 7장). 전용 스레드 하나가 롱 폴링으로 받고, 메시지마다 적립 트랜잭션을 커밋한 뒤 모아서 지운다.
 *
 * <ul>
 *   <li>적립({@link PointLedger#accrueComment}, 출석은 {@link PointLedger#accrueDailyLogin})은 메시지마다 자기
 *       트랜잭션으로 커밋된다. 지우기는 반드시 그 뒤다. 지우고 나서 적립 중에 죽으면 메시지가 사라진다. 커밋 뒤 지우기 전에 죽으면 같은 메시지가 다시 오지만
 *       event_id UNIQUE가 막아 DUPLICATE로 끝난다.
 *   <li>ACCRUED, DUPLICATE, CAPPED는 모두 정상 처리라 지운다.
 *   <li>형식이 깨진 메시지와 적립 중 예외는 지우지 않는다. 가시성 제한 시간 뒤 다시 오고, 받은 횟수가 5를 넘으면 SQS가 DLQ로 옮긴다.
 *   <li>종료: 새로 받지 않고, 지금 처리 중인 메시지까지만 끝낸다. 롱 폴링으로 기다리는 중이면 클라이언트를 닫아 바로 끝낸다. 못 끝낸 메시지는 지워지지 않았으므로
 *       가시성 제한 뒤 다시 온다.
 * </ul>
 *
 * <p>로그에는 eventId, memberId, 결과, 받은 횟수, 사건 시각부터 적립까지 걸린 시간(lagMs)을 남긴다. 메시지 본문은 남기지 않는다.
 */
public class PointEventConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(PointEventConsumer.class);

    private static final Duration MIN_ERROR_DELAY = Duration.ofSeconds(1);
    private static final Duration MAX_ERROR_DELAY = Duration.ofSeconds(30);

    private final SqsClient client;
    private final PointConsumerProperties properties;
    private final PointLedger ledger;
    private final PointConsumerMetrics metrics;

    private volatile boolean running;
    private volatile boolean receiving;
    private volatile Thread worker;
    private boolean clientClosed;

    public PointEventConsumer(
            SqsClient client,
            PointConsumerProperties properties,
            PointLedger ledger,
            PointConsumerMetrics metrics) {
        this.client = client;
        this.properties = properties;
        this.ledger = ledger;
        this.metrics = metrics;
    }

    @Override
    public boolean isAutoStartup() {
        return properties.active();
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        Thread thread = new Thread(this::loop, "point-consumer");
        thread.setDaemon(false);
        worker = thread;
        thread.start();
        log.info(
                "point consumer started: waitTimeSeconds={}, maxMessages={}",
                properties.waitTimeSeconds(),
                properties.maxMessages());
    }

    @Override
    public void stop() {
        Thread thread;
        synchronized (this) {
            if (!running) {
                return;
            }
            running = false;
            thread = worker;
        }
        if (thread == null) {
            return;
        }
        if (receiving) {
            // 롱 폴링으로 기다리는 중이면 처리 중인 메시지가 없다. 동기 HTTP 읽기는 인터럽트로 깨지지 않으므로(IKA-131 테스트에서 15초 대기를
            // 확인했다) 클라이언트를 닫아 연결을 끊는다. 받기는 예외로 끝나고 반복 조건에서 멈춘다.
            closeClient();
        }
        try {
            thread.join(properties.shutdownTimeout().toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        closeClient();
        log.info(
                "point consumer stopped: alive={}, totals: {}", thread.isAlive(), metrics.totals());
    }

    private synchronized void closeClient() {
        if (!clientClosed) {
            clientClosed = true;
            client.close();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void loop() {
        Duration errorDelay = MIN_ERROR_DELAY;
        while (running) {
            List<Message> messages;
            try {
                receiving = true;
                if (!running) {
                    break;
                }
                messages =
                        client.receiveMessage(
                                        request ->
                                                request.queueUrl(properties.queueUrl())
                                                        .waitTimeSeconds(
                                                                properties.waitTimeSeconds())
                                                        .maxNumberOfMessages(
                                                                properties.maxMessages())
                                                        .messageSystemAttributeNames(
                                                                MessageSystemAttributeName
                                                                        .APPROXIMATE_RECEIVE_COUNT))
                                .messages();
            } catch (RuntimeException failure) {
                if (!running) {
                    break;
                }
                log.warn(
                        "point consumer receive failed: error={}, retryInMs={}",
                        failure.getClass().getSimpleName(),
                        errorDelay.toMillis());
                sleep(errorDelay);
                errorDelay = errorDelay.multipliedBy(2);
                if (errorDelay.compareTo(MAX_ERROR_DELAY) > 0) {
                    errorDelay = MAX_ERROR_DELAY;
                }
                continue;
            } finally {
                receiving = false;
            }
            errorDelay = MIN_ERROR_DELAY;
            if (!messages.isEmpty()) {
                processBatch(messages);
            }
        }
    }

    /** 받은 메시지를 하나씩 처리하고, 지울 수 있는 것을 모아 한 번에 지운다. 테스트도 이 메서드로 처리 결과를 확인한다. */
    List<Outcome> processBatch(List<Message> messages) {
        List<Outcome> outcomes = new ArrayList<>();
        List<DeleteMessageBatchRequestEntry> deletes = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            Message message = messages.get(i);
            Outcome outcome = handle(message);
            outcomes.add(outcome);
            metrics.record(outcome);
            if (outcome.deletable()) {
                deletes.add(
                        DeleteMessageBatchRequestEntry.builder()
                                .id(String.valueOf(i))
                                .receiptHandle(message.receiptHandle())
                                .build());
            }
        }
        delete(deletes);
        log.info(
                "point consumer batch: received={}, deleted={}, totals: {}",
                messages.size(),
                deletes.size(),
                metrics.totals());
        return outcomes;
    }

    private Outcome handle(Message message) {
        String receiveCount =
                message.attributes().get(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT);
        AccrualRequest request;
        try {
            request = PointEventParser.parseEvent(message.body());
        } catch (UnprocessableMessageException unprocessable) {
            log.warn(
                    "point consumer unprocessable message, leaving it for DLQ: messageId={},"
                            + " eventId={}, reason={}, receiveCount={}, bodyLength={}",
                    message.messageId(),
                    unprocessable.eventId(),
                    unprocessable.reason(),
                    receiveCount,
                    message.body() == null ? 0 : message.body().length());
            return Outcome.UNPROCESSABLE;
        }
        try {
            AccrualOutcome accrued =
                    switch (request) {
                        case CommentAccrual comment -> ledger.accrueComment(comment);
                        case LoginAccrual login -> ledger.accrueDailyLogin(login);
                    };
            log.info(
                    "point accrual processed: eventId={}, type={}, memberId={}, outcome={},"
                            + " receiveCount={}, lagMs={}",
                    request.eventId(),
                    request instanceof LoginAccrual ? LoginAccrual.TYPE : "COMMENT_CREATED",
                    request.memberId(),
                    accrued,
                    receiveCount,
                    Duration.between(request.occurredAt(), OffsetDateTime.now()).toMillis());
            return Outcome.of(accrued);
        } catch (RuntimeException failure) {
            log.warn(
                    "point accrual failed, leaving it for redelivery: eventId={}, receiveCount={},"
                            + " error={}",
                    request.eventId(),
                    receiveCount,
                    failure.getClass().getSimpleName());
            return Outcome.FAILED;
        }
    }

    private void delete(List<DeleteMessageBatchRequestEntry> deletes) {
        if (deletes.isEmpty()) {
            return;
        }
        try {
            List<BatchResultErrorEntry> failed =
                    client.deleteMessageBatch(
                                    request ->
                                            request.queueUrl(properties.queueUrl())
                                                    .entries(deletes))
                            .failed();
            if (!failed.isEmpty()) {
                metrics.deleteFailed(failed.size());
                log.warn(
                        "point consumer delete partly failed, will see duplicates: count={},"
                                + " codes={}",
                        failed.size(),
                        failed.stream().map(BatchResultErrorEntry::code).toList());
            }
        } catch (RuntimeException failure) {
            // 적립은 이미 커밋됐다. 메시지가 다시 오면 DUPLICATE로 끝나므로 잃는 것은 없다.
            metrics.deleteFailed(deletes.size());
            log.warn(
                    "point consumer delete failed, will see duplicates: count={}, error={}",
                    deletes.size(),
                    failure.getClass().getSimpleName());
        }
    }

    private void sleep(Duration delay) {
        try {
            TimeUnit.MILLISECONDS.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            // 종료가 깨웠다. 반복 조건에서 running을 보고 끝난다.
        }
    }
}
