package com.ikae.snowthing.domain.search.queue;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.context.SmartLifecycle;

import com.ikae.snowthing.domain.search.service.SearchOutboxProcessor;

import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;

/**
 * 색인 이벤트 소비자. 메시지 본문은 event_id뿐이고, 처리기가 현재 원문을 다시 읽어 색인을 바꾼다.
 *
 * <p>지우기는 반드시 색인 커밋 뒤다. 커밋 뒤 지우기 전에 죽으면 같은 메시지가 다시 오지만 이벤트가 이미 DONE이라 지우기만 한다.
 */
@Slf4j
public class SearchQueueConsumer implements SmartLifecycle {

    private static final int MAX_MESSAGES = 10;
    private static final long ERROR_DELAY_SECONDS = 5;
    private static final long SHUTDOWN_TIMEOUT_MILLIS = 15_000;

    private final SqsClient client;
    private final SearchQueueProperties properties;
    private final SearchOutboxProcessor processor;

    private volatile boolean running;
    private volatile boolean receiving;
    private volatile Thread worker;

    SearchQueueConsumer(
            SqsClient client, SearchQueueProperties properties, SearchOutboxProcessor processor) {
        this.client = client;
        this.properties = properties;
        this.processor = processor;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        worker = new Thread(this::loop, "search-queue-consumer");
        worker.start();
        log.info("search queue consumer started");
    }

    /** 처리 중인 메시지까지만 끝낸다. 롱 폴링으로 기다리는 중이면 클라이언트를 닫아 바로 끝낸다. */
    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        if (receiving) {
            client.close();
        }
        try {
            worker.join(SHUTDOWN_TIMEOUT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        client.close();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void loop() {
        while (running) {
            List<Message> messages;
            try {
                receiving = true;
                messages = running ? receive(properties.waitTimeSeconds()) : List.of();
            } catch (RuntimeException failure) {
                if (running) {
                    log.warn(
                            "search queue receive failed: error={}",
                            failure.getClass().getSimpleName());
                    pause();
                }
                continue;
            } finally {
                receiving = false;
            }
            for (Message message : messages) {
                if (!running) {
                    break; // 남은 메시지는 지우지 않았으므로 다시 온다.
                }
                handleSafely(message);
            }
        }
    }

    List<Message> receive(int waitTimeSeconds) {
        return client.receiveMessage(
                        request ->
                                request.queueUrl(properties.queueUrl())
                                        .waitTimeSeconds(waitTimeSeconds)
                                        .maxNumberOfMessages(MAX_MESSAGES)
                                        .messageSystemAttributeNames(
                                                MessageSystemAttributeName
                                                        .APPROXIMATE_RECEIVE_COUNT))
                .messages();
    }

    private void handleSafely(Message message) {
        try {
            handle(message);
        } catch (RuntimeException failure) {
            // 지우지 않았으므로 가시성 제한 시간 뒤 다시 온다.
            log.warn(
                    "search queue message failed: messageId={}, error={}",
                    message.messageId(),
                    failure.getClass().getSimpleName());
        }
    }

    /** 형식이 깨진 메시지는 지우지 않는다. 큐의 재전송 상한을 넘으면 DLQ로 간다. */
    void handle(Message message) {
        long eventId;
        try {
            eventId = Long.parseLong(message.body().strip());
        } catch (NumberFormatException e) {
            log.warn("search queue message is not an event id: messageId={}", message.messageId());
            return;
        }
        int receiveCount =
                Integer.parseInt(
                        message.attributes()
                                .getOrDefault(
                                        MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, "1"));
        if (processor.processDelivered(eventId, receiveCount)) {
            delete(message);
        }
    }

    void delete(Message message) {
        client.deleteMessage(
                request ->
                        request.queueUrl(properties.queueUrl())
                                .receiptHandle(message.receiptHandle()));
    }

    private static void pause() {
        try {
            TimeUnit.SECONDS.sleep(ERROR_DELAY_SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
