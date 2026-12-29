package com.ikae.snowthing.domain.aianswer.service;

import java.util.List;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.aianswer.dto.AiAnswerScope;

import lombok.RequiredArgsConstructor;

/**
 * LLM 없이 공개 글만 찾는다. 라이브톡 봇이 답하지 못했을 때 대신 보여 줄 결과다.
 *
 * <p>라이브톡은 모두가 보는 곳이라 묻는 사람이 누구든 공개 범위로만 찾는다.
 */
@Component
@RequiredArgsConstructor
public class PublicKeywordSearch {

    /** 공개 범위 검색은 회원 번호를 쓰지 않는다. */
    private static final long NO_MEMBER = 0;

    private final AnswerEvidenceRetriever retriever;

    /** 글은 제목, 날씨와 슬로프는 값이 든 문장을 돌려준다. 원문을 다시 읽어 지금 볼 수 있는 것만 남긴 결과다. */
    public List<String> search(String question) {
        return retriever.retrieve(question, AiAnswerScope.PUBLIC, NO_MEMBER).stream()
                .map(
                        evidence ->
                                LiveResortEvidence.isLive(evidence.evidenceId())
                                        ? evidence.text()
                                        : evidence.title())
                .distinct()
                .toList();
    }
}
