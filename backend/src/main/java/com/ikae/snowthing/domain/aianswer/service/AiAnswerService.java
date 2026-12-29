package com.ikae.snowthing.domain.aianswer.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerRequest;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Reason;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Source;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Status;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Usage;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerScope;
import com.ikae.snowthing.domain.aianswer.llm.LlmClient;
import com.ikae.snowthing.domain.aianswer.llm.LlmClients;
import com.ikae.snowthing.domain.aianswer.llm.LlmException;
import com.ikae.snowthing.domain.aianswer.llm.LlmRequest;
import com.ikae.snowthing.domain.aianswer.llm.LlmResult;
import com.ikae.snowthing.domain.aianswer.service.AnswerPrompt.Parsed;
import com.ikae.snowthing.domain.aianswer.service.DailyLlmBudget.Decision;
import com.ikae.snowthing.domain.aianswer.service.DailyLlmBudget.Reservation;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.search.dto.EvidenceSearchCondition;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.SharedRequestLimiter;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;

import lombok.extern.slf4j.Slf4j;

/**
 * 질문에 눈팅 글을 근거로 답한다. 설계: docs/conception/049_ai_answer/01_design.md
 *
 * <p>한도, 캐시, 키워드 검색은 요청 스레드에서 끝낸다. 그래서 외부를 부르기 전에 돌려줄 검색 결과가 이미 있고, 전용 풀이 가득 차거나 외부가 실패해도 그 결과로
 * 답한다.
 *
 * <p>의미 검색은 질문을 외부 임베딩 서비스로 보내므로 LLM 호출과 함께 전용 풀에서 한다.
 */
@Slf4j
@Service
public class AiAnswerService {

    static final String CANNOT_CONFIRM = "눈팅에서 확인할 수 없는 내용이에요.";

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int EXCERPT_CHARS = 200;

    /** 남은 시간이 이보다 짧으면 LLM을 새로 부르지 않는다. 끝나지 못할 호출에 비용만 쓴다. */
    private static final Duration MIN_CALL_TIME = Duration.ofMillis(500);

    private final AiAnswerProperties properties;
    private final AnswerEvidenceRetriever retriever;
    private final AiAnswerCache cache;
    private final DailyLlmBudget budget;
    private final LlmClients clients;
    private final SharedRequestLimiter limiter;
    private final TaskExecutor executor;
    private final Clock clock;

    /** 같은 질문과 같은 근거로 지금 만들고 있는 답. 동시에 온 요청이 LLM을 한 번만 부르게 한다. */
    private final ConcurrentMap<String, CompletableFuture<AiAnswerResponse>> inFlight =
            new ConcurrentHashMap<>();

    public AiAnswerService(
            AiAnswerProperties properties,
            AnswerEvidenceRetriever retriever,
            AiAnswerCache cache,
            DailyLlmBudget budget,
            LlmClients clients,
            SharedRequestLimiter limiter,
            @Qualifier("aiAnswerExecutor") TaskExecutor executor,
            Clock clock) {
        this.properties = properties;
        this.retriever = retriever;
        this.cache = cache;
        this.budget = budget;
        this.clients = clients;
        this.limiter = limiter;
        this.executor = executor;
        this.clock = clock;
    }

    public CompletableFuture<AiAnswerResponse> answer(
            AiAnswerRequest request, CustomUserDetails user) {
        if (!properties.enabled()) {
            throw new CustomException(ErrorCode.AI_ANSWER_UNAVAILABLE);
        }
        boolean admin = user != null && user.getMember().getRole() == Role.ROLE_ADMIN;
        if (user == null || (properties.adminOnly() && !admin)) {
            throw new CustomException(ErrorCode.AI_ANSWER_FORBIDDEN);
        }
        String question = validQuestion(request.question());
        AiAnswerScope scope = validScope(request.scope());
        long memberId = user.getMemberId();
        acquireDailyQuota(memberId, admin);

        boolean shareable = scope == AiAnswerScope.PUBLIC;
        String cacheKey = shareable ? AiAnswerCache.key(scope, question) : null;
        if (shareable) {
            var hit = cache.find(cacheKey);
            if (hit.isPresent()) {
                return CompletableFuture.completedFuture(
                        new AiAnswerResponse(
                                Status.ANSWERED,
                                hit.get().answer(),
                                toSources(hit.get().cited()),
                                null,
                                true,
                                null));
            }
        }

        List<AnswerEvidence> evidence = retriever.retrieve(question, scope, memberId);
        // 의미 검색은 글자가 안 겹쳐도 찾을 수 있고, 날씨는 저장된 값이 없으면 받아 올 수 있어 여기서 끝내지 않는다.
        if (evidence.isEmpty()
                && !retriever.hybridEnabled()
                && !retriever.asksLive(question, scope)) {
            return CompletableFuture.completedFuture(noResult(null));
        }
        Query query = new Query(question, scope, memberId, admin, evidence, cacheKey);
        return shareable ? submitOnce(query) : submit(query, new CompletableFuture<>());
    }

    /**
     * @param keyword 요청 스레드에서 찾은 키워드 결과. 외부가 실패하면 이것으로 답한다
     * @param cacheKey 공개 범위가 아니면 null이고 저장하지 않는다
     */
    private record Query(
            String question,
            AiAnswerScope scope,
            long memberId,
            boolean admin,
            List<AnswerEvidence> keyword,
            String cacheKey) {}

    private CompletableFuture<AiAnswerResponse> submitOnce(Query query) {
        StringBuilder key = new StringBuilder(query.cacheKey());
        query.keyword()
                .forEach(e -> key.append('|').append(e.evidenceId()).append('@').append(e.hash()));
        String flightKey = key.toString();
        CompletableFuture<AiAnswerResponse> created = new CompletableFuture<>();
        CompletableFuture<AiAnswerResponse> running = inFlight.putIfAbsent(flightKey, created);
        if (running != null) {
            return running;
        }
        created.whenComplete((result, error) -> inFlight.remove(flightKey, created));
        return submit(query, created);
    }

    private CompletableFuture<AiAnswerResponse> submit(
            Query query, CompletableFuture<AiAnswerResponse> result) {
        long deadline = System.nanoTime() + properties.totalTimeout().toNanos();
        result.completeOnTimeout(
                searchOnly(query.keyword(), Reason.TIMEOUT, null),
                properties.totalTimeout().toMillis(),
                TimeUnit.MILLISECONDS);
        try {
            executor.execute(
                    () -> {
                        try {
                            result.complete(generate(query, deadline, result));
                        } catch (RuntimeException e) {
                            log.warn("ai answer failed: error={}", e.getClass().getSimpleName());
                            result.complete(
                                    searchOnly(query.keyword(), Reason.PROVIDER_FAILED, null));
                        }
                    });
        } catch (RejectedExecutionException full) {
            log.warn("ai answer pool is full");
            result.complete(searchOnly(query.keyword(), Reason.BUSY, null));
        }
        return result;
    }

    /** 전용 풀에서 돈다. 제공자를 순서대로 시도하고, 모두 실패하면 검색 결과로 답한다. */
    private AiAnswerResponse generate(
            Query query, long deadline, CompletableFuture<AiAnswerResponse> result) {
        if (result.isDone()) {
            // 기다리는 동안 시간이 다 됐다. 받을 사람이 없으니 외부를 부르지 않는다.
            return searchOnly(query.keyword(), Reason.TIMEOUT, null);
        }
        List<AnswerEvidence> evidence = currentEvidence(query);
        Reason reason = Reason.PROVIDER_FAILED;
        Usage spent = null;
        boolean first = true;
        for (LlmClient client : clients.ordered()) {
            if (!first) {
                // 앞 제공자를 기다린 몇 초 사이에 지우거나 숨긴 글을 뺀다.
                evidence = retriever.recheck(evidence);
            }
            first = false;
            if (evidence.isEmpty()) {
                return noResult(spent);
            }
            LlmRequest llmRequest =
                    AnswerPrompt.build(query.question(), evidence, properties.maxOutputTokens());
            if (result.isDone() || remaining(deadline).compareTo(MIN_CALL_TIME) < 0) {
                return searchOnly(evidence, Reason.TIMEOUT, spent);
            }
            Reservation tokens =
                    budget.reserveTokens(query.memberId(), query.admin(), llmRequest.maxTokens());
            if (tokens.decision() != Decision.RESERVED) {
                return searchOnly(
                        evidence,
                        tokens.decision() == Decision.EXCEEDED
                                ? Reason.MEMBER_TOKENS_EXCEEDED
                                : Reason.BUDGET_UNAVAILABLE,
                        spent);
            }
            Reservation reservation = budget.reserve(client.maxCostMicroUsd(llmRequest));
            if (reservation.decision() != Decision.RESERVED) {
                budget.settle(tokens, 0);
                return searchOnly(
                        evidence,
                        reservation.decision() == Decision.EXCEEDED
                                ? Reason.BUDGET_EXCEEDED
                                : Reason.BUDGET_UNAVAILABLE,
                        spent);
            }
            // 예산을 예약하는 동안 쓴 시간을 뺀 값으로 다시 본다.
            Duration remaining = remaining(deadline);
            if (remaining.compareTo(MIN_CALL_TIME) < 0) {
                budget.settle(reservation, 0);
                budget.settle(tokens, 0);
                return searchOnly(evidence, Reason.TIMEOUT, spent);
            }
            long startedAt = System.nanoTime();
            LlmResult llm;
            try {
                Duration timeout =
                        remaining.compareTo(client.timeout()) < 0 ? remaining : client.timeout();
                llm = client.complete(llmRequest, timeout);
            } catch (LlmException e) {
                if (!e.maybeCharged()) {
                    budget.settle(reservation, 0);
                    budget.settle(tokens, 0);
                }
                log.warn(
                        "ai answer provider failed: provider={}, reason={}, durationMs={}",
                        client.name(),
                        e.getMessage(),
                        elapsedMillis(startedAt));
                reason = e.timedOut() ? Reason.TIMEOUT : Reason.PROVIDER_FAILED;
                continue;
            }
            budget.settle(reservation, llm.costMicroUsd());
            long usedTokens = llm.promptTokens() + llm.completionTokens();
            if (usedTokens > 0) {
                // 제공자가 사용량을 주지 않으면 예약한 최대치를 그대로 둔다.
                budget.settle(tokens, usedTokens);
            }
            log.info(
                    "ai answer provider done: provider={}, promptTokens={}, completionTokens={},"
                            + " costMicroUsd={}, durationMs={}",
                    client.name(),
                    llm.promptTokens(),
                    llm.completionTokens(),
                    llm.costMicroUsd(),
                    elapsedMillis(startedAt));
            spent = add(spent, llm);
            Parsed parsed = AnswerPrompt.parse(llm.content(), evidence.size()).orElse(null);
            if (parsed == null) {
                log.warn("ai answer output is not in the agreed format: {}", client.name());
                continue;
            }
            if (!parsed.answerable()) {
                return new AiAnswerResponse(
                        Status.NO_EVIDENCE,
                        CANNOT_CONFIRM,
                        List.of(),
                        Reason.NOT_ANSWERABLE,
                        false,
                        spent);
            }
            if (query.cacheKey() != null) {
                cache.put(query.cacheKey(), parsed.answer(), parsed.citations(), evidence);
            }
            return new AiAnswerResponse(
                    Status.ANSWERED,
                    parsed.answer(),
                    toSources(citedBy(parsed, evidence)),
                    null,
                    false,
                    spent);
        }
        return searchOnly(evidence, reason, spent);
    }

    /** LLM을 부르기 직전의 근거. 의미 검색이 켜져 있으면 둘을 합쳐 새로 찾고, 실패하거나 꺼져 있으면 키워드 결과 중 아직 그대로인 것만 쓴다. */
    private List<AnswerEvidence> currentEvidence(Query query) {
        if (retriever.hybridEnabled()) {
            try {
                return retriever.retrieveHybrid(query.question(), query.scope(), query.memberId());
            } catch (CustomException e) {
                log.warn("ai answer hybrid search failed, using keyword: {}", e.getErrorCode());
            }
        }
        return retriever.asksLive(query.question(), query.scope())
                ? retriever.refresh(query.question(), query.scope(), query.keyword())
                : retriever.recheck(query.keyword());
    }

    private static List<AnswerEvidence> citedBy(Parsed parsed, List<AnswerEvidence> evidence) {
        return parsed.citations().stream().map(evidence::get).toList();
    }

    private static Duration remaining(long deadline) {
        return Duration.ofNanos(deadline - System.nanoTime());
    }

    private static AiAnswerResponse noResult(Usage spent) {
        return new AiAnswerResponse(
                Status.NO_EVIDENCE, CANNOT_CONFIRM, List.of(), Reason.NO_RESULT, false, spent);
    }

    private void acquireDailyQuota(long memberId, boolean admin) {
        String key =
                "snowthing:limits:{ai-answer:"
                        + memberId
                        + "}:"
                        + LocalDate.now(clock.withZone(KST));
        int limit = admin ? properties.adminDailyLimit() : properties.memberDailyLimit();
        var decision = limiter.acquire(List.of(new Limit(key, limit, Duration.ofDays(1))));
        if (!decision.available()) {
            throw new CustomException(ErrorCode.AI_ANSWER_UNAVAILABLE);
        }
        if (!decision.allowed()) {
            throw new CustomException(ErrorCode.AI_ANSWER_LIMIT_EXCEEDED);
        }
    }

    private static String validQuestion(String raw) {
        String question = raw == null ? "" : raw.strip();
        int length = question.codePointCount(0, question.length());
        if (length < EvidenceSearchCondition.MIN_QUERY_LENGTH
                || length > EvidenceSearchCondition.MAX_QUERY_LENGTH) {
            throw new CustomException(ErrorCode.AI_ANSWER_INVALID_REQUEST);
        }
        return question;
    }

    private static AiAnswerScope validScope(String raw) {
        if (raw == null || raw.isBlank()) {
            return AiAnswerScope.PUBLIC;
        }
        try {
            return AiAnswerScope.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.AI_ANSWER_INVALID_REQUEST);
        }
    }

    private static AiAnswerResponse searchOnly(
            List<AnswerEvidence> evidence, Reason reason, Usage spent) {
        return new AiAnswerResponse(
                Status.SEARCH_ONLY, null, toSources(evidence), reason, false, spent);
    }

    private static List<Source> toSources(List<AnswerEvidence> evidence) {
        return evidence.stream()
                .map(
                        e ->
                                new Source(
                                        e.evidenceId(),
                                        e.title(),
                                        e.url(),
                                        AnswerEvidenceRetriever.cut(e.text(), EXCERPT_CHARS)))
                .toList();
    }

    private static Usage add(Usage before, LlmResult llm) {
        if (before == null) {
            return new Usage(
                    llm.provider(), llm.promptTokens(), llm.completionTokens(), llm.costMicroUsd());
        }
        return new Usage(
                llm.provider(),
                before.promptTokens() + llm.promptTokens(),
                before.completionTokens() + llm.completionTokens(),
                before.costMicroUsd() + llm.costMicroUsd());
    }

    private static long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }
}
