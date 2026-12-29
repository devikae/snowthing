package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SyncTaskExecutor;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerRequest;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Reason;
import com.ikae.snowthing.domain.aianswer.llm.LlmClient;
import com.ikae.snowthing.domain.aianswer.llm.LlmClients;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.SharedRequestLimiter;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Decision;
import com.ikae.snowthing.support.StandaloneRedis;

/** 기능 스위치, 관리자 전용, Redis 장애처럼 설정이나 외부 상태가 필요한 갈래를 스프링 없이 본다. */
class AiAnswerGateTest {

    private final AnswerEvidenceRetriever retriever = mock(AnswerEvidenceRetriever.class);
    private final AiAnswerCache cache = mock(AiAnswerCache.class);
    private final SharedRequestLimiter limiter = mock(SharedRequestLimiter.class);
    private final LlmClient llm = mock(LlmClient.class);

    @Test
    @DisplayName("꺼져 있으면 관리자도 503이고 아무것도 부르지 않는다")
    void disabled() {
        AiAnswerService service = service(false, true, mock(DailyLlmBudget.class));

        assertCode(service, Role.ROLE_ADMIN, ErrorCode.AI_ANSWER_UNAVAILABLE);
        verifyNoInteractions(retriever, cache, limiter, llm);
    }

    @Test
    @DisplayName("관리자 전용이면 일반 회원은 403이고 한도, 검색, LLM을 쓰지 않는다")
    void adminOnly() {
        AiAnswerService service = service(true, true, mock(DailyLlmBudget.class));

        assertCode(service, Role.ROLE_USER, ErrorCode.AI_ANSWER_FORBIDDEN);
        verifyNoInteractions(retriever, cache, limiter, llm);
    }

    @Test
    @DisplayName("Redis가 죽어 예산을 확인할 수 없으면 LLM을 부르지 않고 검색 결과를 준다")
    void budgetUnavailable() {
        try (StandaloneRedis dead = StandaloneRedis.unreachable()) {
            when(limiter.acquire(anyList())).thenReturn(new Decision(true, 0));
            when(cache.find(anyString())).thenReturn(Optional.empty());
            when(retriever.retrieve(anyString(), any(), anyLong()))
                    .thenReturn(List.of(new AnswerEvidence("P:1:1", "h", "제목", "/u", "본문")));
            when(retriever.recheck(anyList())).thenAnswer(call -> call.getArgument(0));
            AiAnswerProperties properties = properties(true, true);
            AiAnswerService service =
                    service(
                            true,
                            true,
                            new DailyLlmBudget(dead.template(), properties, Clock.systemUTC()));

            AiAnswerResponse response =
                    service.answer(new AiAnswerRequest("바인딩 각도", null), user(Role.ROLE_ADMIN))
                            .join();

            assertThat(response.reason()).isEqualTo(Reason.BUDGET_UNAVAILABLE);
            assertThat(response.sources()).hasSize(1);
            org.mockito.Mockito.verify(llm, org.mockito.Mockito.never()).complete(any(), any());
        }
    }

    private static void assertCode(AiAnswerService service, Role role, ErrorCode code) {
        assertThatThrownBy(() -> service.answer(new AiAnswerRequest("바인딩 각도", null), user(role)))
                .isInstanceOfSatisfying(
                        CustomException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private AiAnswerService service(boolean enabled, boolean adminOnly, DailyLlmBudget budget) {
        return new AiAnswerService(
                properties(enabled, adminOnly),
                retriever,
                cache,
                budget,
                new LlmClients(List.of(llm)),
                limiter,
                new SyncTaskExecutor(),
                Clock.systemUTC());
    }

    private static AiAnswerProperties properties(boolean enabled, boolean adminOnly) {
        return new AiAnswerProperties(
                enabled, adminOnly, 0, 0, 0, 0, 500_000, null, 0, 0, null, 0, 0, 0, 0, null, null);
    }

    private static CustomUserDetails user(Role role) {
        CustomUserDetails details = mock(CustomUserDetails.class);
        Member member = mock(Member.class);
        when(member.getRole()).thenReturn(role);
        when(details.getMember()).thenReturn(member);
        when(details.getMemberId()).thenReturn(1L);
        return details;
    }
}
