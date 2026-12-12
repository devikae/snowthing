package com.ikae.snowthing.domain.chat.report;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.global.security.ContentWriteRateLimiter;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

/** 라이브톡 메시지 신고. 비회원도 신고할 수 있다(/api/v1/chat/** 전체 허용, CSRF 검사는 그대로). 글, 댓글 신고와 같은 횟수 제한을 쓴다. */
@RestController
@RequiredArgsConstructor
public class ChatMessageReportController {

    private final ChatMessageReportService reportService;
    private final ContentWriteRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/api/v1/chat/messages/{messageId}/reports")
    public ResponseEntity<Void> report(
            @PathVariable String messageId,
            @Valid @RequestBody ChatMessageReportRequest request,
            @AuthenticationPrincipal CustomUserDetails user,
            HttpServletRequest httpRequest) {
        String clientIp = clientIpResolver.resolve(httpRequest);
        rateLimiter.check(user, clientIp, ContentWriteRateLimiter.Action.CONTENT_REPORT);
        reportService.report(messageId, request, user, clientIp);
        return ResponseEntity.noContent().build();
    }
}
