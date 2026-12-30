package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ikae.snowthing.domain.aianswer.dto.AiAnswerRequest;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Reason;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Status;
import com.ikae.snowthing.domain.member.entity.Member;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
        properties = {
            "snowthing.ai-answer.enabled=true",
            "snowthing.ai-answer.admin-only=false",
            "snowthing.ai-answer.member-daily-limit=3",
            "snowthing.ai-answer.daily-budget-micro-usd=100000",
            "snowthing.ai-answer.total-timeout=1500ms",
            "snowthing.ai-answer.primary.timeout=700ms",
            "snowthing.ai-answer.secondary.timeout=700ms",
            "snowthing.ai-answer.pool-size=2",
            "snowthing.ai-answer.queue-capacity=2"
        })
@AutoConfigureMockMvc
class AiAnswerIntegrationTest extends AiAnswerTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String QUESTION = "덕스탠스 바인딩 각도 추천";
    private static final String TITLE = "덕스탠스 바인딩 각도 추천해 주세요";
    private static final String BODY = "바인딩 각도는 전경 15도, 후경 -6도에서 시작해 보세요.";

    @Autowired private MockMvc mockMvc;
    @Autowired private AiAnswerService service;
    @Autowired private DailyLlmBudget budget;

    // 권한

    @Test
    @DisplayName("비로그인은 401, 질문 길이나 범위가 틀리면 400이고 LLM을 부르지 않는다")
    void rejectsInvalidRequests() throws Exception {
        MvcResult anonymous = mockMvc.perform(request(QUESTION, "PUBLIC").with(csrf())).andReturn();
        assertThat(anonymous.getResponse().getStatus()).isEqualTo(401);
        assertThat(call(other, "각", "PUBLIC").status()).isEqualTo(400);
        assertThat(call(other, "가".repeat(101), "PUBLIC").status()).isEqualTo(400);
        assertThat(call(other, QUESTION, "ALL").status()).isEqualTo(400);
        assertThat(PRIMARY.calls()).isZero();
    }

    @Test
    @DisplayName("공개 글을 근거로 답하고, 근거 링크와 사용량을 함께 준다")
    void answersFromPublicPosts() throws Exception {
        String publicId = indexedPost(writer, TITLE, BODY);

        Result result = call(other, QUESTION, "PUBLIC");

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.body().path("status").asString()).isEqualTo("ANSWERED");
        assertThat(result.body().path("sources").path(0).path("url").asString()).contains(publicId);
        assertThat(result.body().path("usage").path("promptTokens").asInt()).isEqualTo(100);
        assertThat(PRIMARY.sentText()).contains("전경 15도");
    }

    @Test
    @DisplayName("내 글 범위에서는 내가 쓴 글과 내 스크랩만 LLM에 간다")
    void mineUsesOnlyOwnedPosts() {
        indexedPost(writer, TITLE, "작성자만의 바인딩 각도 비밀메모AAA");
        String scrapped = indexedPost(writer, TITLE, "스크랩한 바인딩 각도 글BBB");
        indexedPost(other, TITLE, "내가 쓴 바인딩 각도 글CCC");
        scrap(other, scrapped);

        AiAnswerResponse mine = ask(other, QUESTION, "MINE");

        assertThat(mine.status()).isEqualTo(Status.ANSWERED);
        assertThat(PRIMARY.sentText())
                .contains("BBB", "CCC", "질문한 사람이 쓴 글", "질문한 사람이 스크랩한 글")
                .doesNotContain("AAA");

        PRIMARY.reset();
        AiAnswerResponse none = ask(admin, QUESTION, "MINE");
        assertThat(none.reason()).isEqualTo(Reason.NO_RESULT);
        assertThat(PRIMARY.calls()).isZero();
    }

    @Test
    @DisplayName("다른 사람의 쪽지는 어떤 범위로 물어도 LLM에 가지 않는다")
    void directMessagesNeverReachLlm() {
        indexedPost(writer, TITLE, BODY);
        directMessage(writer, admin, "덕스탠스 바인딩 각도 추천 쪽지미끼 9999");

        for (String scope : List.of("PUBLIC", "MINE")) {
            ask(other, "덕스탠스 바인딩 각도 추천 쪽지미끼", scope);
        }

        assertThat(PRIMARY.sentText()).doesNotContain("9999");
    }

    @Test
    @DisplayName("내 글로 만든 답은 다른 회원에게 재사용되지 않는다")
    void personalAnswersAreNotShared() {
        indexedPost(writer, TITLE, BODY);

        assertThat(ask(writer, QUESTION, "MINE").status()).isEqualTo(Status.ANSWERED);
        assertThat(ask(other, QUESTION, "MINE").reason()).isEqualTo(Reason.NO_RESULT);
        assertThat(ask(writer, QUESTION, "MINE").cached()).isFalse();
        assertThat(redis.keys("snowthing:ai-answer:v*")).isEmpty();
    }

    // 최신성

    @Test
    @DisplayName("색인이 아직 옛 상태여도 삭제, 숨김 글은 빠지고 수정 글은 새 내용이 간다")
    void staleIndexNeverReachesLlm() {
        String deleted = indexedPost(writer, TITLE, "바인딩 각도 삭제된내용111");
        String hidden = indexedPost(writer, TITLE, "바인딩 각도 숨긴내용222");
        String edited = indexedPost(writer, TITLE, "바인딩 각도 옛내용333");
        delete(writer, deleted);
        hide(hidden);
        edit(writer, edited, TITLE, "바인딩 각도 새내용444");

        ask(other, QUESTION, "PUBLIC");

        assertThat(PRIMARY.sentText()).contains("444").doesNotContain("111", "222", "333");
    }

    // 캐시

    @Test
    @DisplayName("같은 공개 질문은 표기만 달라도 캐시로 답하고 LLM을 다시 부르지 않는다")
    void reusesPublicAnswer() {
        indexedPost(writer, TITLE, BODY);

        AiAnswerResponse first = ask(other, QUESTION, "PUBLIC");
        AiAnswerResponse second = ask(writer, "  덕스탠스  바인딩 각도 추천?? ", "PUBLIC");

        assertThat(second.cached()).isTrue();
        assertThat(second.answer()).isEqualTo(first.answer());
        assertThat(second.sources()).isEqualTo(first.sources());
        assertThat(second.usage()).isNull();
        assertThat(PRIMARY.calls()).isEqualTo(1);
    }

    @Test
    @DisplayName("근거 글이 수정, 삭제, 숨김되면 색인이 늦어도 캐시를 바로 버린다")
    void discardsCacheWhenEvidenceChanges() {
        String publicId = indexedPost(writer, TITLE, BODY);
        ask(other, QUESTION, "PUBLIC");

        edit(writer, publicId, TITLE, "바인딩 각도는 전경 18도로 바꿨습니다.");
        assertThat(ask(other, QUESTION, "PUBLIC").cached()).isFalse();
        assertThat(PRIMARY.calls()).isEqualTo(2);

        // 제목도 LLM에 가므로 제목만 고쳐도 새로 답한다.
        edit(writer, publicId, "덕스탠스 바인딩 각도 추천 수정", "바인딩 각도는 전경 18도로 바꿨습니다.");
        assertThat(ask(other, QUESTION, "PUBLIC").cached()).isFalse();
        assertThat(PRIMARY.calls()).isEqualTo(3);
        assertThat(ask(admin, QUESTION, "PUBLIC").cached()).isTrue();

        hide(publicId);
        AiAnswerResponse afterHide = ask(admin, QUESTION, "PUBLIC");
        assertThat(afterHide.cached()).isFalse();
        assertThat(afterHide.reason()).isEqualTo(Reason.NO_RESULT);
        assertThat(PRIMARY.calls()).isEqualTo(3);
    }

    @Test
    @DisplayName("관리자가 먼저 물어 저장된 답에도 숨긴 글은 없고, 일반 회원에게 그대로 줘도 안전하다")
    void adminAnswerIsSafeForMembers() {
        indexedPost(writer, TITLE, BODY);
        hide(indexedPost(writer, TITLE, "바인딩 각도 숨긴내용222"));

        AiAnswerResponse byAdmin = ask(admin, QUESTION, "PUBLIC");
        AiAnswerResponse byMember = ask(other, QUESTION, "PUBLIC");

        assertThat(PRIMARY.sentText()).doesNotContain("222");
        assertThat(byAdmin.sources()).hasSize(1);
        assertThat(byMember.cached()).isTrue();
        assertThat(byMember.sources()).isEqualTo(byAdmin.sources());
    }

    @Test
    @DisplayName("1차 제공자를 기다리는 사이 지운 글은 2차 제공자에게 가지 않는다")
    void deletedWhileWaitingIsNotSentToSecondary() throws Exception {
        String publicId = indexedPost(writer, TITLE, BODY);
        PRIMARY.delay(Duration.ofSeconds(4));

        var waiting = service.answer(new AiAnswerRequest(QUESTION, null), details(other));
        Thread.sleep(200);
        delete(writer, publicId);

        assertThat(waiting.join().status()).isEqualTo(Status.NO_EVIDENCE);
        assertThat(SECONDARY.calls()).isZero();
    }

    @Test
    @DisplayName("같은 질문이 동시에 와도 LLM은 한 번만 부른다")
    void sharesConcurrentCalls() {
        indexedPost(writer, TITLE, BODY);
        PRIMARY.delay(Duration.ofMillis(400));

        List<CompletableFuture<AiAnswerResponse>> futures = new ArrayList<>();
        for (Member member : List.of(writer, other, admin)) {
            futures.add(service.answer(new AiAnswerRequest(QUESTION, null), details(member)));
        }

        assertThat(futures)
                .allSatisfy(f -> assertThat(f.join().status()).isEqualTo(Status.ANSWERED));
        assertThat(PRIMARY.calls()).isEqualTo(1);
    }

    // 비용

    @Test
    @DisplayName("하루 한도를 넘으면 429이고 LLM을 부르지 않는다")
    void enforcesDailyLimit() throws Exception {
        indexedPost(writer, TITLE, BODY);
        for (int i = 0; i < 3; i++) {
            assertThat(call(other, QUESTION + i, "PUBLIC").status()).isEqualTo(200);
        }
        PRIMARY.reset();

        Result blocked = call(other, QUESTION + "마지막", "PUBLIC");

        assertThat(blocked.status()).isEqualTo(429);
        assertThat(blocked.body().path("code").asString()).isEqualTo("AI_ANSWER_003");
        assertThat(PRIMARY.calls()).isZero();
    }

    @Test
    @DisplayName("검색 결과가 없거나 질문과 거의 겹치지 않으면 LLM 없이 확인할 수 없다고 답한다")
    void shortCircuitsWithoutEvidence() {
        indexedPost(writer, "리프트 대기 시간", "주말 오전에는 리프트 줄이 깁니다.");

        AiAnswerResponse response = ask(other, "리프트권 환불 규정과 위약금 계산 방법", "PUBLIC");

        assertThat(response.status()).isEqualTo(Status.NO_EVIDENCE);
        assertThat(response.reason()).isEqualTo(Reason.NO_RESULT);
        assertThat(PRIMARY.calls()).isZero();
    }

    @Test
    @DisplayName("서비스 예산이 모자라면 LLM을 부르지 않고 검색 결과를 주며, 예약분은 되돌린다")
    void stopsAtServiceBudget() {
        indexedPost(writer, TITLE, BODY);
        redis.opsForValue().set(budget.todayKey(), "99999");

        AiAnswerResponse response = ask(other, QUESTION, "PUBLIC");

        assertThat(response.reason()).isEqualTo(Reason.BUDGET_EXCEEDED);
        assertThat(response.sources()).isNotEmpty();
        assertThat(PRIMARY.calls()).isZero();
        assertThat(redis.opsForValue().get(budget.todayKey())).isEqualTo("99999");
    }

    @Test
    @DisplayName("성공하면 실제 비용만, 429면 0원, 시간 초과면 예약한 최대 비용이 남는다")
    void settlesBudget() {
        indexedPost(writer, TITLE, BODY);
        AiAnswerResponse success = ask(other, QUESTION, "PUBLIC");
        assertThat(spent()).isEqualTo(success.usage().costMicroUsd());

        redis.delete(redis.keys("snowthing:ai-answer:*"));
        PRIMARY.status(429);
        SECONDARY.status(429);
        ask(other, QUESTION, "PUBLIC");
        assertThat(spent()).isZero();

        PRIMARY.reset();
        PRIMARY.delay(Duration.ofSeconds(3));
        ask(other, QUESTION, "PUBLIC");
        assertThat(spent()).isGreaterThan(success.usage().costMicroUsd());
    }

    @Test
    @DisplayName("회원의 하루 토큰이 모자라면 LLM을 부르지 않고 검색 결과를 주며, 다른 회원은 그대로 쓴다")
    void stopsAtMemberTokens() {
        indexedPost(writer, TITLE, BODY);
        redis.opsForValue().set(budget.memberTokenKey(other.getId()), "39999");

        AiAnswerResponse blocked = ask(other, QUESTION, "PUBLIC");

        assertThat(blocked.reason()).isEqualTo(Reason.MEMBER_TOKENS_EXCEEDED);
        assertThat(blocked.sources()).isNotEmpty();
        assertThat(PRIMARY.calls()).isZero();
        assertThat(spent()).isZero();

        AiAnswerResponse allowed = ask(writer, QUESTION, "PUBLIC");
        assertThat(allowed.status()).isEqualTo(Status.ANSWERED);
        assertThat(redis.opsForValue().get(budget.memberTokenKey(writer.getId())))
                .isEqualTo(
                        String.valueOf(
                                allowed.usage().promptTokens()
                                        + allowed.usage().completionTokens()));
    }

    // 장애

    @Test
    @DisplayName("1차가 429면 2차로 답하고, 둘 다 실패하면 검색 결과를 준다")
    void fallsBack() {
        indexedPost(writer, TITLE, BODY);
        PRIMARY.status(429);

        AiAnswerResponse bySecondary = ask(other, QUESTION, "MINE");
        assertThat(bySecondary.reason()).isEqualTo(Reason.NO_RESULT);

        bySecondary = ask(writer, QUESTION, "MINE");
        assertThat(bySecondary.status()).isEqualTo(Status.ANSWERED);
        assertThat(bySecondary.usage().provider()).isEqualTo("secondary");

        SECONDARY.status(500);
        AiAnswerResponse searchOnly = ask(writer, QUESTION, "MINE");
        assertThat(searchOnly.status()).isEqualTo(Status.SEARCH_ONLY);
        assertThat(searchOnly.reason()).isEqualTo(Reason.PROVIDER_FAILED);
        assertThat(searchOnly.sources()).isNotEmpty();
    }

    @Test
    @DisplayName("LLM이 멈추면 전체 제한 시간 안에 검색 결과로 답한다")
    void answersWithSearchResultsOnTimeout() {
        indexedPost(writer, TITLE, BODY);
        PRIMARY.delay(Duration.ofSeconds(4));
        SECONDARY.delay(Duration.ofSeconds(4));
        long startedAt = System.nanoTime();

        AiAnswerResponse response = ask(other, QUESTION, "PUBLIC");

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
                .isLessThan(Duration.ofSeconds(3));
        assertThat(response.status()).isEqualTo(Status.SEARCH_ONLY);
        assertThat(response.reason()).isEqualTo(Reason.TIMEOUT);
        assertThat(response.sources()).isNotEmpty();
    }

    @Test
    @DisplayName("전용 풀이 가득 차면 기다리지 않고 검색 결과로 답한다")
    void rejectsWhenPoolIsFull() {
        indexedPost(writer, TITLE, BODY);
        PRIMARY.delay(Duration.ofMillis(600));

        List<CompletableFuture<AiAnswerResponse>> futures = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Member member = List.of(writer, other, admin).get(i % 3);
            futures.add(service.answer(new AiAnswerRequest(QUESTION + i, null), details(member)));
        }

        // 스레드 2 + 대기 2를 넘은 둘은 이미 끝나 있다.
        List<AiAnswerResponse> done =
                futures.stream()
                        .filter(CompletableFuture::isDone)
                        .map(CompletableFuture::join)
                        .toList();
        assertThat(done).hasSize(2).allSatisfy(r -> assertThat(r.reason()).isEqualTo(Reason.BUSY));
        futures.forEach(CompletableFuture::join);
    }

    @Test
    @DisplayName("약속한 형식이 아닌 출력은 버리고, 답이 없다는 판단은 그대로 전한다")
    void handlesOutputs() {
        indexedPost(writer, TITLE, BODY);
        PRIMARY.respond(user -> "그냥 글");
        SECONDARY.respond(user -> "{\"answerable\":false,\"answer\":\"\",\"citations\":[]}");

        AiAnswerResponse response = ask(other, QUESTION, "PUBLIC");

        assertThat(response.reason()).isEqualTo(Reason.NOT_ANSWERABLE);
        // 쓸 수 없는 출력에도 돈은 나갔으므로 두 번의 사용량을 더한다.
        assertThat(response.usage().promptTokens()).isEqualTo(200);
        assertThat(redis.keys("snowthing:ai-answer:v*")).isEmpty();
    }

    private long spent() {
        String value = redis.opsForValue().get(budget.todayKey());
        return value == null ? 0 : Long.parseLong(value);
    }

    private AiAnswerResponse ask(Member member, String question, String scope) {
        return service.answer(new AiAnswerRequest(question, scope), details(member)).join();
    }

    private record Result(int status, JsonNode body) {}

    private Result call(Member member, String question, String scope) throws Exception {
        MvcResult result =
                mockMvc.perform(request(question, scope).with(csrf()).with(user(details(member))))
                        .andReturn();
        if (result.getRequest().isAsyncStarted()) {
            result = mockMvc.perform(asyncDispatch(result)).andReturn();
        }
        return new Result(
                result.getResponse().getStatus(),
                JSON.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }

    private static MockHttpServletRequestBuilder request(String question, String scope) {
        return post("/api/v1/ai/answers")
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("question", question, "scope", scope)));
    }
}
