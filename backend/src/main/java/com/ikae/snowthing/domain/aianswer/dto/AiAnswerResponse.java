package com.ikae.snowthing.domain.aianswer.dto;

import java.util.List;

/**
 * @param answer ANSWERED와 NO_EVIDENCE에만 있다
 * @param reason ANSWERED가 아닌 이유
 * @param usage 이번 요청이 쓴 LLM 사용량. LLM을 부르지 않았으면 null
 */
public record AiAnswerResponse(
        Status status,
        String answer,
        List<Source> sources,
        Reason reason,
        boolean cached,
        Usage usage) {

    public enum Status {
        ANSWERED,
        NO_EVIDENCE,
        SEARCH_ONLY
    }

    public enum Reason {
        NO_RESULT,
        NOT_ANSWERABLE,
        TIMEOUT,
        BUSY,
        MEMBER_TOKENS_EXCEEDED,
        BUDGET_EXCEEDED,
        BUDGET_UNAVAILABLE,
        PROVIDER_FAILED
    }

    public record Source(String evidenceId, String title, String url, String excerpt) {}

    public record Usage(
            String provider, long promptTokens, long completionTokens, long costMicroUsd) {}
}
