package com.ikae.snowthing.domain.aianswer.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerScope;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;

/**
 * 공개 글로 만든 답변만 보관한다. 내 글로 만든 답은 넣지 않는다.
 *
 * <p>꺼낼 때 LLM에 넘겼던 근거를 모두 다시 읽어 해시를 비교한다. 인용하지 않은 근거도 답에 영향을 줬을 수 있어 함께 본다. 하나라도 바뀌었거나 볼 수 없으면 버린다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiAnswerCache {

    record Ref(String evidenceId, String hash) {}

    record Entry(String answer, List<Integer> citations, List<Ref> evidence) {}

    record Hit(String answer, List<AnswerEvidence> cited) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final StringRedisTemplate redis;
    private final AnswerEvidenceRetriever retriever;
    private final AiAnswerProperties properties;

    static String key(AiAnswerScope scope, String question) {
        return "snowthing:ai-answer:v"
                + AnswerPrompt.VERSION
                + ":"
                + scope
                + ":"
                + sha256(question);
    }

    Optional<Hit> find(String key) {
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                return Optional.empty();
            }
            Entry entry = JSON.readValue(json, Entry.class);
            List<AnswerEvidence> current = new ArrayList<>();
            for (Ref ref : entry.evidence()) {
                Optional<AnswerEvidence> evidence =
                        retriever.findUnchanged(ref.evidenceId(), ref.hash());
                if (evidence.isEmpty()) {
                    redis.delete(key);
                    return Optional.empty();
                }
                current.add(evidence.get());
            }
            return Optional.of(
                    new Hit(entry.answer(), entry.citations().stream().map(current::get).toList()));
        } catch (RuntimeException e) {
            log.warn("ai answer cache read failed: error={}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    void put(String key, String answer, List<Integer> citations, List<AnswerEvidence> allEvidence) {
        try {
            List<Ref> refs =
                    allEvidence.stream().map(e -> new Ref(e.evidenceId(), e.hash())).toList();
            redis.opsForValue()
                    .set(
                            key,
                            JSON.writeValueAsString(new Entry(answer, citations, refs)),
                            properties.cacheTtl());
        } catch (RuntimeException e) {
            log.warn("ai answer cache write failed: error={}", e.getClass().getSimpleName());
        }
    }

    /** 띄어쓰기 수, 대소문자, 끝의 문장 부호만 다른 질문을 같은 질문으로 본다. 뜻이 비슷한 질문은 묶지 않는다. */
    private static String normalize(String question) {
        return Normalizer.normalize(question, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .replaceAll("[?!.~\\s]+$", "")
                .strip();
    }

    private static String sha256(String question) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(normalize(question).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
