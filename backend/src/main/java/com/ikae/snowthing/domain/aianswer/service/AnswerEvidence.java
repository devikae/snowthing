package com.ikae.snowthing.domain.aianswer.service;

import com.ikae.snowthing.domain.search.dto.PostOwnership;

/**
 * LLM에 넘길 근거 하나. 색인 사본이 아니라 방금 다시 읽은 원문이다.
 *
 * @param ownership 질문한 사람과 글의 관계. MINE 범위에서만 넣는다. 공개 답변은 캐시로 여러 회원이 나눠 쓰므로 null이다
 */
record AnswerEvidence(
        String evidenceId,
        String hash,
        String title,
        String url,
        String text,
        PostOwnership ownership) {

    AnswerEvidence(String evidenceId, String hash, String title, String url, String text) {
        this(evidenceId, hash, title, url, text, null);
    }

    AnswerEvidence ownedAs(PostOwnership value) {
        return new AnswerEvidence(evidenceId, hash, title, url, text, value);
    }
}
