package com.ikae.snowthing.domain.chat.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.ikae.snowthing.domain.chat.dto.ChatMessageResponse;
import com.ikae.snowthing.domain.chat.dto.SenderDto;
import com.ikae.snowthing.domain.chat.service.ChatRecentHistoryBuffer;
import com.ikae.snowthing.domain.contentreport.entity.ReportReason;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.notification.DiscordNotifier;

/** 라이브톡 신고는 최근 대화에 남은 메시지만 받고, 운영자에게 Discord로 알리며, 같은 사람의 같은 신고는 한 번만 받는다 (IKA-151). */
class ChatMessageReportServiceTest {

    private final ChatRecentHistoryBuffer buffer = new ChatRecentHistoryBuffer();
    private final DiscordNotifier notifier = mock(DiscordNotifier.class);
    private final ChatMessageReportService service = new ChatMessageReportService(buffer, notifier);

    @Test
    @DisplayName("최근 대화의 메시지를 신고하면 보낸 사람과 본문, 사유를 운영자에게 알린다")
    void reportsRecentMessage() {
        buffer.append(message("m-1", "나쁜 말"), "1.2.3.4");

        service.report(
                "m-1", new ChatMessageReportRequest(ReportReason.SPAM, " 도배 "), null, "5.6.7.8");

        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(notifier).event(sent.capture());
        assertThat(sent.getValue())
                .contains("라이브톡 신고 (비회원)", "SPAM", "졸린펭귄#1234", "나쁜 말", "m-1", "신고 내용: 도배")
                .doesNotContain("1.2.3.4", "5.6.7.8");
    }

    @Test
    @DisplayName("같은 사람이 같은 메시지를 다시 신고하면 중복으로 막는다")
    void rejectsDuplicate() {
        buffer.append(message("m-2", "광고"), "1.2.3.4");
        ChatMessageReportRequest request = new ChatMessageReportRequest(ReportReason.SPAM, null);
        service.report("m-2", request, null, "5.6.7.8");

        assertThatThrownBy(() -> service.report("m-2", request, null, "5.6.7.8"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_DUPLICATE);
    }

    @Test
    @DisplayName("비회원은 같은 IPv6 /64 대역이면 같은 사람으로 보고 중복을 막는다")
    void groupsGuestIpv6ByPrefix() {
        buffer.append(message("m-3", "광고"), "1.2.3.4");
        ChatMessageReportRequest request = new ChatMessageReportRequest(ReportReason.SPAM, null);
        service.report("m-3", request, null, "2001:db8:1:2::1");

        assertThatThrownBy(() -> service.report("m-3", request, null, "2001:db8:1:2::2"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_DUPLICATE);
    }

    @Test
    @DisplayName("최근 대화에 없는 메시지는 404다")
    void rejectsUnknownMessage() {
        assertThatThrownBy(
                        () ->
                                service.report(
                                        "gone",
                                        new ChatMessageReportRequest(ReportReason.OTHER, null),
                                        null,
                                        "5.6.7.8"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND);
    }

    private static ChatMessageResponse message(String id, String content) {
        return new ChatMessageResponse(
                id, new SenderDto(null, "졸린펭귄#1234"), "ALL", content, "2026-12-12T09:00:00");
    }
}
