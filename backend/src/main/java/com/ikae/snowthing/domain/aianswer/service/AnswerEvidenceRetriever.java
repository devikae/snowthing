package com.ikae.snowthing.domain.aianswer.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerScope;
import com.ikae.snowthing.domain.aianswer.service.LiveResortEvidence.Lookup;
import com.ikae.snowthing.domain.search.dto.EvidenceDetailResponse;
import com.ikae.snowthing.domain.search.dto.EvidenceSearchCondition;
import com.ikae.snowthing.domain.search.dto.EvidenceSearchItemResponse;
import com.ikae.snowthing.domain.search.dto.PostOwnership;
import com.ikae.snowthing.domain.search.entity.SearchSourceType;
import com.ikae.snowthing.domain.search.semantic.SemanticSearchSupport;
import com.ikae.snowthing.domain.search.service.EvidenceService;
import com.ikae.snowthing.domain.search.service.EvidenceService.HybridItems;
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

    /**
     * 질문 글자 조각 중 근거에 있어야 하는 최소 비율. ngram 검색은 두 글자만 겹쳐도 결과를 주므로 무관한 글을 여기서 뺀다. 뜻이 충분히 가까우면({@code
     * min-similarity}) 글자가 겹치지 않아도 남긴다.
     */
    static final double MIN_OVERLAP = 0.25;

    private static final int CANDIDATES_PER_EVIDENCE = 3;

    private final EvidenceService evidenceService;
    private final AiAnswerProperties properties;
    private final SemanticSearchSupport semantic;
    private final LiveResortEvidence live;

    /** 의미 검색이 켜져 있어 {@link #retrieveHybrid}를 쓸 수 있는지. */
    boolean hybridEnabled() {
        return semantic.enabled();
    }

    /** 날씨나 슬로프를 물어 지금 값을 외부에서 받아 와야 할 수 있는지. 내 글 범위에서는 쓰지 않는다. */
    boolean asksLive(String question, AiAnswerScope scope) {
        return scope == AiAnswerScope.PUBLIC && live.asks(question);
    }

    /** 키워드 검색과 저장된 날씨, 슬로프 값. DB와 캐시만 쓰므로 요청 스레드에서 불러도 된다. */
    List<AnswerEvidence> retrieve(String question, AiAnswerScope scope, long memberId) {
        int candidates = candidates();
        List<EvidenceSearchItemResponse> items =
                scope == AiAnswerScope.MINE
                        ? evidenceService.searchOwned(question, memberId, candidates)
                        : evidenceService
                                .search(
                                        new EvidenceSearchCondition(
                                                question, candidates, null, null, null))
                                .items();
        return withLive(
                question, scope, Lookup.STORED, select(items, Map.of(), question, scope, memberId));
    }

    /**
     * 키워드와 의미 검색을 합친다. 외부 임베딩 서비스를 기다리므로 AI 전용 스레드에서만 부른다.
     *
     * @throws CustomException 임베딩 서비스가 실패했거나 벡터가 너무 많다. 호출한 쪽이 키워드 결과로 답한다
     */
    List<AnswerEvidence> retrieveHybrid(String question, AiAnswerScope scope, long memberId) {
        HybridItems found =
                evidenceService.searchHybrid(
                        question, scope == AiAnswerScope.MINE ? memberId : null, candidates());
        return withLive(
                question,
                scope,
                Lookup.MAY_FETCH,
                select(found.items(), found.similarities(), question, scope, memberId));
    }

    /** 의미 검색 없이 LLM을 부르기 직전. 글은 다시 확인하고, 날씨와 슬로프는 없으면 받아 온다. AI 전용 스레드에서만 부른다. */
    List<AnswerEvidence> refresh(
            String question, AiAnswerScope scope, List<AnswerEvidence> evidence) {
        List<AnswerEvidence> posts =
                evidence.stream().filter(e -> !LiveResortEvidence.isLive(e.evidenceId())).toList();
        return withLive(question, scope, Lookup.MAY_FETCH, recheck(posts));
    }

    /** 날씨와 슬로프를 앞에 두고 합쳐서 근거 수 상한을 지킨다. */
    private List<AnswerEvidence> withLive(
            String question, AiAnswerScope scope, Lookup lookup, List<AnswerEvidence> posts) {
        if (!asksLive(question, scope)) {
            return posts;
        }
        return Stream.concat(
                        live.find(question, lookup).stream()
                                .map(
                                        e ->
                                                new AnswerEvidence(
                                                        e.evidenceId(),
                                                        e.hash(),
                                                        e.title(),
                                                        e.url(),
                                                        cut(
                                                                e.text(),
                                                                properties.maxEvidenceChars()))),
                        posts.stream())
                .limit(properties.maxEvidence())
                .toList();
    }

    /** LLM을 부르기 직전에 다시 본다. 찾은 뒤 기다리는 사이에 수정, 삭제, 숨김된 근거를 뺀다. */
    List<AnswerEvidence> recheck(List<AnswerEvidence> evidence) {
        return evidence.stream()
                .filter(e -> findUnchanged(e.evidenceId(), e.hash()).isPresent())
                .toList();
    }

    private int candidates() {
        return Math.min(
                EvidenceSearchCondition.MAX_SIZE,
                properties.maxEvidence() * CANDIDATES_PER_EVIDENCE);
    }

    private List<AnswerEvidence> select(
            List<EvidenceSearchItemResponse> items,
            Map<String, Double> similarities,
            String question,
            AiAnswerScope scope,
            long memberId) {
        Set<String> questionGrams = bigrams(question);
        Set<String> seen = new HashSet<>();
        List<AnswerEvidence> result = new ArrayList<>();
        for (EvidenceSearchItemResponse item : items) {
            if (result.size() == properties.maxEvidence()) {
                break;
            }
            PostOwnership ownership = null;
            if (scope == AiAnswerScope.MINE) {
                ownership =
                        evidenceService.findOwnership(item.postPublicId(), memberId).orElse(null);
                if (ownership == null) {
                    continue;
                }
            }
            PostOwnership owned = ownership;
            readCurrent(item)
                    .filter(evidence -> seen.add(evidence.evidenceId()))
                    .filter(
                            evidence ->
                                    similarities.getOrDefault(item.evidenceId(), 0.0)
                                                    >= properties.minSimilarity()
                                            || overlap(questionGrams, evidence) >= MIN_OVERLAP)
                    .ifPresent(evidence -> result.add(evidence.ownedAs(owned)));
        }
        return result;
    }

    /** 근거 원문이 저장할 때와 같으면 현재 내용을 돌려준다. 수정, 삭제, 숨김이면 비어 있다. */
    Optional<AnswerEvidence> findUnchanged(String evidenceId, String hash) {
        if (LiveResortEvidence.isLive(evidenceId)) {
            return live.current(evidenceId).filter(e -> hash == null || hash.equals(e.hash()));
        }
        try {
            AnswerEvidence current = toEvidence(evidenceService.getEvidence(evidenceId, null));
            return hash == null || hash.equals(current.hash())
                    ? Optional.of(current)
                    : Optional.empty();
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
                hash(detail),
                detail.title(),
                detail.url(),
                cut(detail.text(), properties.maxEvidenceChars()));
    }

    /** 제목도 LLM에 가므로 제목만 바뀌어도 다른 근거로 본다. 본문 해시는 제목을 담지 않는다. */
    private static String hash(EvidenceDetailResponse detail) {
        return detail.chunkHash() + ":" + detail.title();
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
