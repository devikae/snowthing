package com.ikae.snowthing.domain.push.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ikae.snowthing.domain.message.event.DirectMessageSentEvent;
import com.ikae.snowthing.domain.notification.event.NotificationsCreatedEvent;
import com.ikae.snowthing.domain.notification.event.NotificationsCreatedEvent.Item;
import com.ikae.snowthing.domain.push.config.AppPushProperties;
import com.ikae.snowthing.domain.push.entity.AppPushDevice;
import com.ikae.snowthing.domain.push.repository.AppPushDeviceRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * 알림이나 쪽지가 커밋된 뒤 받는 사람의 앱 기기로 Expo 푸시를 보낸다(IKA-149).
 *
 * <p>AFTER_COMMIT이라 롤백된 알림과 쪽지는 보내지 않는다. 앱 푸시 전용 풀에서 보내므로 댓글 작성이나 쪽지 전송은 Expo 응답을 기다리지 않는다. 여기서 무엇이
 * 실패해도 이미 저장된 알림과 쪽지에는 영향이 없고 경고 로그만 남긴다.
 *
 * <p>receipt는 Expo 권장대로 일정 시간 뒤 한 번 확인한다. 예약은 메모리에만 있어 그사이 서버가 다시 뜨면 건너뛴다. 그 기기는 다음 발송 ticket에서 다시
 * 걸러진다.
 */
@Slf4j
@Component
public class AppPushListener {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final AppPushProperties properties;
    private final AppPushDeviceRepository deviceRepository;
    private final ExpoPushSender sender;
    private final TaskScheduler scheduler;
    private final Executor executor;
    private final Clock clock;

    public AppPushListener(
            AppPushProperties properties,
            AppPushDeviceRepository deviceRepository,
            ExpoPushSender sender,
            @Qualifier("taskScheduler") TaskScheduler scheduler,
            @Qualifier("appPushTaskExecutor") Executor executor,
            Clock clock) {
        this.properties = properties;
        this.deviceRepository = deviceRepository;
        this.sender = sender;
        this.scheduler = scheduler;
        this.executor = executor;
        this.clock = clock;
    }

    @Async("appPushTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNotificationsCreated(NotificationsCreatedEvent event) {
        if (!properties.enabled() || event.items().isEmpty()) {
            return;
        }
        Map<Long, Item> byReceiver = new LinkedHashMap<>();
        event.items().forEach(item -> byReceiver.putIfAbsent(item.receiverId(), item));
        Map<Long, Content> contents = new LinkedHashMap<>();
        byReceiver.forEach(
                (receiverId, item) ->
                        contents.put(
                                receiverId,
                                new Content(PushMessages.body(item), PushMessages.url(item))));
        safely(() -> dispatch(contents));
    }

    @Async("appPushTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDirectMessageSent(DirectMessageSentEvent event) {
        if (!properties.enabled()) {
            return;
        }
        Content content =
                new Content(
                        PushMessages.DIRECT_MESSAGE_BODY,
                        PushMessages.directMessageUrl(event.messageId()));
        safely(() -> dispatch(Map.of(event.receiverId(), content)));
    }

    /** 받는 사람별 내용을 그 사람의 기기마다 한 건씩 보내고 결과대로 토큰을 정리한다. */
    void dispatch(Map<Long, Content> contents) {
        List<AppPushDevice> devices =
                deviceRepository.findAllByMemberIdInOrderByIdAsc(contents.keySet());
        if (devices.isEmpty()) {
            return;
        }
        List<ExpoPushSender.Message> messages = new ArrayList<>(devices.size());
        for (AppPushDevice device : devices) {
            Content content = contents.get(device.getMemberId());
            messages.add(
                    new ExpoPushSender.Message(
                            device.getToken(),
                            PushMessages.TITLE,
                            content.body(),
                            Map.of("url", content.url())));
        }
        // 기기를 읽은 뒤에 다시 등록된 기기는 이번 결과로 지우지 않는다(등록하면 last_used_at이 이 시각보다 뒤가 된다).
        LocalDateTime readAt = now();
        ExpoPushSender.SendResult result = sender.send(messages);
        removeUnregistered(result.unregistered(), readAt);
        LocalDateTime touchedAt = now();
        if (!result.delivered().isEmpty()) {
            deviceRepository.touch(result.delivered(), touchedAt);
        }
        if (!result.tickets().isEmpty() && !properties.receiptDelay().isZero()) {
            Map<String, String> tickets = Map.copyOf(result.tickets());
            scheduler.schedule(
                    () -> executor.execute(() -> safely(() -> checkReceipts(tickets, touchedAt))),
                    Instant.now(clock).plus(properties.receiptDelay()));
        }
    }

    /** 발송 뒤({@code sentAt}) 다시 등록되거나 다른 발송에 쓰인 토큰은 지우지 않는다. */
    void checkReceipts(Map<String, String> tickets, LocalDateTime sentAt) {
        removeUnregistered(sender.unregisteredFromReceipts(tickets), sentAt);
    }

    private void removeUnregistered(Set<String> tokens, LocalDateTime usedAt) {
        if (!tokens.isEmpty()) {
            int removed = deviceRepository.deleteByTokensNotUsedAfter(tokens, usedAt);
            log.info("앱 푸시 기기 정리 count={}", removed);
        }
    }

    /** DATETIME(6)과 같은 마이크로초 단위로 자른다. 비교할 때 나노초 차이로 어긋나지 않게 한다. */
    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(KST)).truncatedTo(ChronoUnit.MICROS);
    }

    private static void safely(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("앱 푸시 처리 실패 cause={}", e.getClass().getSimpleName(), e);
        }
    }

    record Content(String body, String url) {}
}
