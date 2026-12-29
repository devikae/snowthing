package com.ikae.snowthing.domain.aianswer.llm;

import java.util.List;

/** 시도 순서대로 놓인 제공자 목록. */
public record LlmClients(List<LlmClient> ordered) {

    public LlmClients {
        ordered = List.copyOf(ordered);
    }
}
