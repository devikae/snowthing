package com.ikae.snowthing.domain.aianswer.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 답변 설정 (IKA-236). 설계: docs/conception/049_ai_answer/01_design.md 9장
 *
 * @param enabled 기능을 켤지. false면 503이고 검색도 LLM도 부르지 않는다
 * @param adminOnly true면 관리자만 쓸 수 있다
 * @param memberDailyLimit 일반 회원 하루 질문 수
 * @param adminDailyLimit 관리자 하루 질문 수
 * @param memberDailyTokens 일반 회원이 하루에 쓸 수 있는 입력과 출력 토큰 합계
 * @param adminDailyTokens 관리자 하루 토큰 합계
 * @param dailyBudgetMicroUsd 서비스 전체 하루 예산. 100만분의 1달러 단위
 * @param totalTimeout 제출부터 응답까지의 상한. 대기와 2차 제공자를 포함한다
 * @param poolSize LLM 호출 전용 스레드 수
 * @param queueCapacity 전용 풀 대기 수. 넘치면 바로 검색 결과를 준다
 * @param cacheTtl 공개 답변 보관 시간
 * @param maxEvidence LLM에 넘길 근거 수
 * @param maxEvidenceChars 근거 하나의 최대 글자 수
 * @param minSimilarity 질문과 뜻이 이만큼 가까우면 글자가 겹치지 않아도 근거로 쓴다(코사인 유사도). 모델마다 값의 범위가 달라 모델을 바꾸면 다시 정해야
 *     한다
 * @param maxOutputTokens LLM 출력 토큰 상한
 * @param primary 1차 제공자
 * @param secondary 2차 제공자
 */
@ConfigurationProperties(prefix = "snowthing.ai-answer")
public record AiAnswerProperties(
        boolean enabled,
        boolean adminOnly,
        int memberDailyLimit,
        int adminDailyLimit,
        long memberDailyTokens,
        long adminDailyTokens,
        long dailyBudgetMicroUsd,
        Duration totalTimeout,
        int poolSize,
        int queueCapacity,
        Duration cacheTtl,
        int maxEvidence,
        int maxEvidenceChars,
        double minSimilarity,
        int maxOutputTokens,
        Provider primary,
        Provider secondary) {

    public AiAnswerProperties {
        memberDailyLimit = memberDailyLimit > 0 ? memberDailyLimit : 10;
        adminDailyLimit = adminDailyLimit > 0 ? adminDailyLimit : 50;
        memberDailyTokens = memberDailyTokens > 0 ? memberDailyTokens : 40_000;
        adminDailyTokens = adminDailyTokens > 0 ? adminDailyTokens : 200_000;
        totalTimeout = totalTimeout != null ? totalTimeout : Duration.ofSeconds(8);
        poolSize = poolSize > 0 ? poolSize : 8;
        queueCapacity = queueCapacity > 0 ? queueCapacity : 16;
        cacheTtl = cacheTtl != null ? cacheTtl : Duration.ofMinutes(10);
        maxEvidence = maxEvidence > 0 ? maxEvidence : 5;
        maxEvidenceChars = maxEvidenceChars > 0 ? maxEvidenceChars : 600;
        minSimilarity = minSimilarity > 0 ? minSimilarity : 0.70;
        maxOutputTokens = maxOutputTokens > 0 ? maxOutputTokens : 400;
    }

    /**
     * OpenAI 호환 제공자 하나. 가격은 토큰 100만 개당 100만분의 1달러다(0.30달러면 300000).
     *
     * @param reasoningEffort 비어 있으면 보내지 않는다. Gemini 3 계열은 추론을 끌 수 없어 minimal을 쓴다
     * @param disableThinking true면 {@code thinking: {type: disabled}}를 보낸다(DeepSeek)
     */
    public record Provider(
            String baseUrl,
            String model,
            String apiKey,
            Duration timeout,
            String reasoningEffort,
            boolean disableThinking,
            long inputMicroUsdPerMillion,
            long outputMicroUsdPerMillion) {

        public Provider {
            timeout = timeout != null ? timeout : Duration.ofSeconds(5);
        }

        public boolean configured() {
            return hasText(baseUrl) && hasText(model) && hasText(apiKey);
        }

        private static boolean hasText(String value) {
            return value != null && !value.isBlank();
        }

        /** 키가 로그에 남지 않게 한다. */
        @Override
        public String toString() {
            return "Provider[baseUrl=" + baseUrl + ", model=" + model + "]";
        }
    }
}
