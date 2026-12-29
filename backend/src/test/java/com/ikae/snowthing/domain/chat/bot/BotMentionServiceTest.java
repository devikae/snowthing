package com.ikae.snowthing.domain.chat.bot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import com.ikae.snowthing.domain.aianswer.service.PublicKeywordSearch;
import com.ikae.snowthing.domain.chat.dto.ChatErrorResponse;
import com.ikae.snowthing.domain.chat.dto.ChatMessageResponse;
import com.ikae.snowthing.domain.chat.service.ChatService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.global.config.BotProperties;
import com.ikae.snowthing.global.security.BotDelegationTokenService;
import com.ikae.snowthing.global.security.CustomUserDetails;

class BotMentionServiceTest {

    private BotMentionDetector detector;
    private BotDelegationTokenService tokenService;
    private BotGateway gateway;
    private ChatService chatService;
    private BotMentionService service;
    private CustomUserDetails userDetails;
    private com.ikae.snowthing.global.security.SharedRequestLimiter sharedLimiter;
    private SimpMessagingTemplate messagingTemplate;
    private BotProperties properties;
    private PublicKeywordSearch keywordSearch;

    @BeforeEach
    void setUp() {
        detector = mock(BotMentionDetector.class);
        tokenService = mock(BotDelegationTokenService.class);
        gateway = mock(BotGateway.class);
        chatService = mock(ChatService.class);
        sharedLimiter = mock(com.ikae.snowthing.global.security.SharedRequestLimiter.class);
        when(sharedLimiter.acquire(any()))
                .thenReturn(
                        new com.ikae.snowthing.global.security.SharedRequestLimiter.Decision(
                                true, 0));
        keywordSearch = mock(PublicKeywordSearch.class);
        messagingTemplate = mock(SimpMessagingTemplate.class);
        properties =
                new BotProperties(
                        true,
                        URI.create("http://127.0.0.1:3100"),
                        "0123456789abcdef0123456789abcdef",
                        "abcdef0123456789abcdef0123456789",
                        Duration.ofSeconds(60),
                        Duration.ofSeconds(15));
        service =
                new BotMentionService(
                        properties,
                        detector,
                        tokenService,
                        gateway,
                        chatService,
                        messagingTemplate,
                        Runnable::run,
                        sharedLimiter,
                        keywordSearch);

        Member member =
                Member.builder()
                        .publicId("0191a1b2-c3d4-e5f6-a7b8-c9d0e1f2a3b4")
                        .email("bot-test@snowthing.org")
                        .nickname("봇테스터")
                        .build();
        ReflectionTestUtils.setField(member, "id", 1L);
        userDetails = new CustomUserDetails(member);

        when(detector.questionFrom(any())).thenReturn(Optional.of("최근 매물 알려줘"));
        when(tokenService.issue(any(), any())).thenReturn("delegation-token");
        when(gateway.answer(any())).thenReturn(new BotAnswerResponse("request-1", "최근 매물입니다."));
        when(chatService.createBotMessage(any(), any()))
                .thenReturn(
                        new ChatMessageResponse(
                                "bot-message",
                                null,
                                "GENERAL",
                                "최근 매물입니다.",
                                "2026-10-20T16:00:00"));
    }

    @Test
    void globalBudgetBoundsRequestsAcrossDifferentAccounts() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        when(sharedLimiter.acquire(any()))
                .thenAnswer(
                        invocation ->
                                new com.ikae.snowthing.global.security.SharedRequestLimiter
                                        .Decision(true, calls.incrementAndGet() <= 60 ? 0 : 3600));
        for (long id = 1; id <= 61; id++) {
            Member member =
                    Member.builder()
                            .publicId("public-" + id)
                            .email("account-" + id + "@example.com")
                            .nickname("테스터")
                            .build();
            ReflectionTestUtils.setField(member, "id", id);
            service.submit(
                    new ChatMessageResponse(
                            "message-" + id, null, "GENERAL", "@bot 최근 매물", "2026-11-01T00:00:00"),
                    new CustomUserDetails(member));
        }
        verify(gateway, times(60)).answer(any());
        verify(messagingTemplate)
                .convertAndSendToUser(
                        org.mockito.ArgumentMatchers.eq("account-61@example.com"),
                        org.mockito.ArgumentMatchers.eq("/queue/errors"),
                        any(Object.class));
    }

    @Test
    void queueRejectionCannotConsumeSharedBudget() {
        org.mockito.Mockito.reset(sharedLimiter);
        service =
                new BotMentionService(
                        properties,
                        detector,
                        tokenService,
                        gateway,
                        chatService,
                        messagingTemplate,
                        task -> {
                            throw new java.util.concurrent.RejectedExecutionException();
                        },
                        sharedLimiter,
                        keywordSearch);
        service.submit(
                new ChatMessageResponse("queued", null, "GENERAL", "@bot test", "now"),
                userDetails);
        org.mockito.Mockito.verifyNoInteractions(sharedLimiter, gateway);
        verify(messagingTemplate)
                .convertAndSendToUser(
                        org.mockito.ArgumentMatchers.eq(userDetails.getUsername()),
                        org.mockito.ArgumentMatchers.eq("/queue/errors"),
                        any(Object.class));
    }

    @Test
    void unavailableSharedBudgetNotifiesOnlyTheRequesterWithoutCallingGateway() {
        when(sharedLimiter.acquire(any()))
                .thenReturn(
                        new com.ikae.snowthing.global.security.SharedRequestLimiter.Decision(
                                false, 60));
        service.submit(
                new ChatMessageResponse("unavailable", null, "GENERAL", "@bot test", "now"),
                userDetails);
        org.mockito.Mockito.verifyNoInteractions(gateway);
        verify(messagingTemplate)
                .convertAndSendToUser(
                        org.mockito.ArgumentMatchers.eq(userDetails.getUsername()),
                        org.mockito.ArgumentMatchers.eq("/queue/errors"),
                        any(Object.class));
    }

    @Test
    @DisplayName("같은 사용자의 봇 호출은 분당 한 번만 처리한다")
    void submit_RateLimitsToOneRequestPerMinute() {
        ChatMessageResponse first =
                new ChatMessageResponse(
                        "message-1", null, "GENERAL", "@bot 최근 매물 알려줘", "2026-10-20T16:00:00");
        ChatMessageResponse second =
                new ChatMessageResponse(
                        "message-2", null, "GENERAL", "@bot 최근 게시글 알려줘", "2026-10-20T16:00:01");

        service.submit(first, userDetails);
        service.submit(second, userDetails);

        verify(gateway, times(1)).answer(any());
    }

    @Test
    @DisplayName("봇이 시간 초과로 실패하면 LLM 없이 찾은 글 제목을 올리고, 연락처가 든 제목은 뺀다")
    void fallsBackToSearchResults() {
        when(gateway.answer(any())).thenThrow(new ResourceAccessException("timeout"));
        when(keywordSearch.search("최근 매물 알려줘"))
                .thenReturn(List.of("데크 팝니다", "문의 010-1234-5678", "부츠 팝니다"));

        service.submit(mention(), userDetails);

        verify(chatService)
                .createBotMessage("GENERAL", BotMentionService.FALLBACK_PREFIX + "데크 팝니다 / 부츠 팝니다");
        verify(messagingTemplate, never()).convertAndSendToUser(any(), any(), any(Object.class));
    }

    @Test
    @DisplayName("찾은 글도 없으면 물어본 사람에게만 알린다")
    void notifiesRequesterWhenNothingFound() {
        when(gateway.answer(any())).thenThrow(new ResourceAccessException("timeout"));
        when(keywordSearch.search(any())).thenReturn(List.of());

        service.submit(mention(), userDetails);

        verify(chatService, never()).createBotMessage(any(), any());
        assertThat(requesterError()).isEqualTo("CHAT_014");
    }

    @Test
    @DisplayName("유해성 검사에 걸린 질문은 검색 결과로도 답하지 않는다")
    void rejectedQuestionHasNoFallback() {
        when(gateway.answer(any()))
                .thenThrow(new HttpClientErrorException(HttpStatus.UNPROCESSABLE_ENTITY));

        service.submit(mention(), userDetails);

        verify(keywordSearch, never()).search(any());
        verify(chatService, never()).createBotMessage(any(), any());
        assertThat(requesterError()).isEqualTo("CHAT_013");
    }

    private static ChatMessageResponse mention() {
        return new ChatMessageResponse("m", null, "GENERAL", "@bot 최근 매물 알려줘", "now");
    }

    private String requesterError() {
        ArgumentCaptor<Object> error = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate)
                .convertAndSendToUser(
                        eq(userDetails.getUsername()), eq("/queue/errors"), error.capture());
        return ((ChatErrorResponse) error.getValue()).code();
    }
}
