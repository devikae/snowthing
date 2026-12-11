package com.ikae.snowthing.domain.chat.report;

import java.time.Duration;

import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.ikae.snowthing.domain.chat.dto.ChatMessageResponse;
import com.ikae.snowthing.domain.chat.service.ChatRecentHistoryBuffer;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.notification.DiscordNotifier;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.extern.slf4j.Slf4j;

/**
 * 라이브톡 메시지 신고 (IKA-151, 앱 심사 1.2).
 *
 * <p>라이브톡은 본문을 DB에 저장하지 않는 정책이라 신고도 DB에 남기지 않는다. 최근 대화(서버 버퍼 30개)에 남아 있는 메시지만 신고할 수 있고, 운영자에게
 * Discord #이벤트 채널로 보낸 사람 닉네임과 본문을 바로 알린다. 운영자는 관리자 라이브톡 화면에서 가리기나 차단으로 조치한다.
 *
 * <p>같은 사람이 같은 메시지를 다시 신고하면 막는다. 기록은 서버 메모리에 두 시간만 둔다(최근 대화 IP 기록과 같은 기간).
 */
@Slf4j
@Service
public class ChatMessageReportService {

    static final int CONTENT_PREVIEW_LENGTH = 300;

    private final ChatRecentHistoryBuffer recentHistory;
    private final DiscordNotifier notifier;
    private final Cache<String, Boolean> reported =
            Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(Duration.ofHours(2)).build();

    public ChatMessageReportService(
            ChatRecentHistoryBuffer recentHistory, DiscordNotifier notifier) {
        this.recentHistory = recentHistory;
        this.notifier = notifier;
    }

    public void report(
            String messageId,
            ChatMessageReportRequest request,
            CustomUserDetails user,
            String clientIp) {
        ChatMessageResponse message =
                recentHistory
                        .findMessage(messageId)
                        .orElseThrow(
                                () ->
                                        new CustomException(
                                                ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND));
        Long memberId = user == null ? null : user.getMemberId();
        // 비회원은 요청 제한과 같은 기준(IPv6는 /64)으로 묶는다.
        String reporterKey =
                memberId != null
                        ? "m:" + memberId
                        : "ip:" + ClientIpResolver.normalizeForLimit(clientIp);
        if (reported.asMap().putIfAbsent(reporterKey + "|" + messageId, Boolean.TRUE) != null) {
            throw new CustomException(ErrorCode.CONTENT_REPORT_DUPLICATE);
        }
        if (!notifier.eventEnabled()) {
            log.warn("라이브톡 신고를 받았지만 Discord 이벤트 채널이 꺼져 있다: messageId={}", messageId);
        }
        notifier.event(format(message, request, memberId != null));
    }

    static String format(
            ChatMessageResponse message, ChatMessageReportRequest request, boolean memberReporter) {
        String sender = message.sender() == null ? "알 수 없음" : message.sender().nickname();
        String detail =
                request.detail() == null || request.detail().isBlank()
                        ? ""
                        : "\n신고 내용: " + request.detail().trim();
        return "🚩 라이브톡 신고 ("
                + (memberReporter ? "회원" : "비회원")
                + ")\n사유: "
                + request.reason()
                + "\n보낸 사람: "
                + sender
                + "\n메시지: "
                + preview(message.content())
                + "\n메시지 ID: "
                + message.messageId()
                + detail
                + "\n관리자 > 라이브톡 화면에서 가리기나 차단으로 조치해 주세요.";
    }

    private static String preview(String content) {
        if (content == null) return "";
        return content.length() <= CONTENT_PREVIEW_LENGTH
                ? content
                : content.substring(0, CONTENT_PREVIEW_LENGTH) + "…";
    }
}
