package com.ikae.snowthing.domain.aianswer.llm;

/**
 * @param system 요청마다 같은 고정 지침. 앞에 두어 제공자의 접두사 캐시가 걸리게 한다
 * @param user 질문과 근거. 요청마다 달라진다
 */
public record LlmRequest(String system, String user, int maxOutputTokens) {}
