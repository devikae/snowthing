package com.ikae.snowthing.domain.aianswer.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerScope;
import com.ikae.snowthing.domain.search.dto.EvidenceDetailResponse;
import com.ikae.snowthing.domain.search.dto.EvidenceSearchCondition;
import com.ikae.snowthing.domain.search.dto.EvidenceSearchItemResponse;
import com.ikae.snowthing.domain.search.entity.SearchSourceType;
import com.ikae.snowthing.domain.search.service.EvidenceService;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;

/**
 * 질문한 사람이 볼 수 있는 근거만 고른다.
 *
 * <ol>
 *   <li>후보를 고르는 SQL에 공개 범위와 회원 ID 조건이 들어 있다. 볼 수 없는 글은 후보가 되지 않는다.
 *   <li>후보마다 원문을 다시 읽어 공개 범위를 다시 검사한다. MINE은 소유 여부도 다시 확인한다. 색인이 늦어도 지운 글이나 옛 내용이 LLM에 가지 않는다.
 * </ol>
 */
@Component
@RequiredArgsConstructor
public class AnswerEvidenceRetriever {

    /** 질문 글자 조각 중 근거에 있어야 하는 최소 비율. ngram 검색은 두 글자만 겹쳐도 결과를 주므로 무관한 글을 여기서 뺀다. */
    static final double MIN_OVERLAP = 0.25;

    private static final int CANDIDATES_PER_EVIDENCE = 3;

    private final EvidenceService evidenceService;
    private final AiAnswerProperties properties;

    List<AnswerEvidence> retrieve(String question, AiAnswerScope scope, long memberId) {
        int candidates =
                Math.min(
                        EvidenceSearchCondition.MAX_SIZE,
                        properties.maxEvidence() * CANDIDATES_PER_EVIDENCE);
        List<EvidenceSearchItemResponse> items =
                scope == AiAnswerScope.MINE
                        ? evidenceService.searchOwned(question, memberId, candidates)
                        : evidenceService
                                .search(
                                        new EvidenceSearchCondition(
                                                question, candidates, null, null, null))
                                .items();
        Set<String> questionGrams = bigrams(question);
        Set<String> seen = new HashSet<>();
        List<AnswerEvidence> result = new ArrayList<>();
        for (EvidenceSearchItemResponse item : items) {
            if (result.size() == properties.maxEvidence()) {
                break;
            }
            if (scope == AiAnswerScope.MINE
                    && !evidenceService.isOwned(item.postPublicId(), memberId)) {
                continue;
            }
            readCurrent(item)
                    .filter(evidence -> seen.add(evidence.evidenceId()))
                    .filter(evidence -> overlap(questionGrams, evidence) >= MIN_OVERLAP)
                    .ifPresent(result::add);
        }
        return result;
    }

    /** 근거 원문이 저장할 때와 같으면 현재 내용을 돌려준다. 수정, 삭제, 숨김이면 비어 있다. */
    Optional<AnswerEvidence> findUnchanged(String evidenceId, String hash) {
        try {
            return Optional.of(toEvidence(evidenceService.getEvidence(evidenceId, hash)));
        } catch (CustomException changedOrGone) {
            return Optional.empty();
        }
    }

    /** 제목이 걸리면 답이 들어 있을 본문 첫 구간을 대신 읽는다. 본문이 비었으면 제목을 쓴다. */
    private Optional<AnswerEvidence> readCurrent(EvidenceSearchItemResponse item) {
        String id = item.evidenceId();
        if (item.sourceType() == SearchSourceType.POST && item.chunkNo() == 0) {
            Optional<AnswerEvidence> body =
                    findUnchanged(id.substring(0, id.lastIndexOf(':')) + ":1", null);
            if (body.isPresent()) {
                return body;
            }
        }
        return findUnchanged(id, null);
    }

    private AnswerEvidence toEvidence(EvidenceDetailResponse detail) {
        return new AnswerEvidence(
                detail.evidenceId(),
                detail.chunkHash(),
                detail.title(),
                detail.url(),
                cut(detail.text(), properties.maxEvidenceChars()));
    }

    static String cut(String text, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(maxChars - 1)) ? maxChars - 1 : maxChars;
        return text.substring(0, end);
    }

    private static double overlap(Set<String> questionGrams, AnswerEvidence evidence) {
        if (questionGrams.isEmpty()) {
            return 1;
        }
        Set<String> found = bigrams(evidence.title() + " " + evidence.text());
        long hits = questionGrams.stream().filter(found::contains).count();
        return (double) hits / questionGrams.size();
    }

    static Set<String> bigrams(String text) {
        Set<String> grams = new LinkedHashSet<>();
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            for (int i = 0; i + 2 <= word.length(); i++) {
                grams.add(word.substring(i, i + 2));
            }
        }
        return grams;
    }
}
