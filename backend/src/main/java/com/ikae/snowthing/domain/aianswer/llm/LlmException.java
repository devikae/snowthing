package com.ikae.snowthing.domain.aianswer.llm;

/** 제공자 호출 실패. 메시지에 응답 본문, 질문, 키를 넣지 않는다. */
public class LlmException extends RuntimeException {

    private static final String TIMEOUT = "timeout";

    private final boolean maybeCharged;

    /**
     * @param maybeCharged 제공자가 요금을 매겼을 수 있으면 true. 시간 초과처럼 결과를 모르는 경우다. 이때는 예약한 예산을 돌려주지 않는다
     */
    public LlmException(String message, boolean maybeCharged) {
        super(message);
        this.maybeCharged = maybeCharged;
    }

    public static LlmException timeout() {
        return new LlmException(TIMEOUT, true);
    }

    public boolean timedOut() {
        return TIMEOUT.equals(getMessage());
    }

    public boolean maybeCharged() {
        return maybeCharged;
    }
}
