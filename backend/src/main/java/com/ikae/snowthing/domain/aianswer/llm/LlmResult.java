package com.ikae.snowthing.domain.aianswer.llm;

/** 비용은 100만분의 1달러 단위다. 제공자가 사용량을 주지 않으면 최대 비용으로 본다. */
public record LlmResult(
        String provider,
        String content,
        long promptTokens,
        long completionTokens,
        long costMicroUsd) {}
