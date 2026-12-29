package com.ikae.snowthing.domain.aianswer.llm;

import java.nio.charset.StandardCharsets;

/**
 * @param system 요청마다 같은 고정 지침. 앞에 두어 제공자의 접두사 캐시가 걸리게 한다
 * @param user 질문과 근거. 요청마다 달라진다
 */
public record LlmRequest(String system, String user, int maxOutputTokens) {

    /** 메시지 틀에 붙는 토큰 여유분. */
    private static final int MESSAGE_OVERHEAD_TOKENS = 32;

    /** 토큰 하나는 적어도 1바이트라서 UTF-8 바이트 수가 입력 토큰 수의 상한이다. */
    public long maxInputTokens() {
        return (long) system.getBytes(StandardCharsets.UTF_8).length
                + user.getBytes(StandardCharsets.UTF_8).length
                + MESSAGE_OVERHEAD_TOKENS;
    }

    public long maxTokens() {
        return maxInputTokens() + maxOutputTokens;
    }
}
