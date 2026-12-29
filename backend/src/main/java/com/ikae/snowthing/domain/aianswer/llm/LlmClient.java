package com.ikae.snowthing.domain.aianswer.llm;

import java.time.Duration;

/** LLM 제공자 하나. 구현은 주어진 시간 안에 결과를 주거나 {@link LlmException}을 던져야 한다. */
public interface LlmClient {

    String name();

    /** 이 제공자에 정한 호출 하나의 제한 시간. */
    Duration timeout();

    LlmResult complete(LlmRequest request, Duration timeout);

    /** 이 요청에 나올 수 있는 최대 비용. 100만분의 1달러 단위이고 올림한다. */
    long maxCostMicroUsd(LlmRequest request);
}
