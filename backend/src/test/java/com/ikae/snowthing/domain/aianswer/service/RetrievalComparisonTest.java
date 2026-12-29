package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import com.ikae.snowthing.domain.aianswer.dto.AiAnswerScope;
import com.ikae.snowthing.domain.search.dto.EvidenceSearchCondition;
import com.ikae.snowthing.domain.search.dto.EvidenceSearchItemResponse;
import com.ikae.snowthing.domain.search.semantic.EmbeddingProvider;
import com.ikae.snowthing.domain.search.semantic.EmbeddingResult;
import com.ikae.snowthing.domain.search.semantic.HashingEmbeddingProvider;
import com.ikae.snowthing.domain.search.semantic.HttpEmbeddingProvider;
import com.ikae.snowthing.domain.search.semantic.SemanticSearchProperties;
import com.ikae.snowthing.domain.search.service.EvidenceService;
import com.ikae.snowthing.domain.search.service.EvidenceService.HybridItems;
import com.ikae.snowthing.domain.search.service.SearchEmbeddingIndexer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 키워드, 의미, 하이브리드가 정답 글을 상위 5개 안에 찾는지 같은 질문으로 비교한다 (IKA-236). 결과는 build/ai-answer-retrieval.md.
 *
 * <p>{@code SNOWTHING_EVAL_EMBEDDING_API_KEY}가 있을 때만 실제 임베딩 서비스를 부른다. 보내는 것은 가상 글과 만든 질문뿐이다. 키가 없으면
 * 키워드만 재고, 나머지는 글자 겹침만 보는 해시 제공자로 끝까지 도는지만 확인한 뒤 미측정으로 적는다.
 */
@SpringBootTest(
        properties = {
            "snowthing.search.semantic.enabled=true",
            "spring.datasource.hikari.maximum-pool-size=4",
            "spring.jpa.hibernate.ddl-auto=update"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(RetrievalComparisonTest.Config.class)
class RetrievalComparisonTest extends AiAnswerTestBase {

    private static final Path REPORT = Path.of("build", "ai-answer-retrieval.md");
    private static final int TOP = 5;

    @Autowired private EvidenceService evidence;
    @Autowired private AnswerEvidenceRetriever retriever;
    @Autowired private SearchEmbeddingIndexer indexer;

    private final Map<String, String> keyOf = new HashMap<>();

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        EmbeddingProvider comparisonProvider() {
            return realKey() == null ? new HashingEmbeddingProvider() : new PacedProvider();
        }
    }

    /** 무료 등급의 분당 호출 제한에 걸리지 않게 천천히 한 문장씩 보낸다. */
    private static class PacedProvider implements EmbeddingProvider {

        private static final long PAUSE_MILLIS = 700;

        private final EmbeddingProvider delegate =
                new HttpEmbeddingProvider(
                        new SemanticSearchProperties.Http(
                                env(
                                        "SNOWTHING_EVAL_EMBEDDING_BASE_URL",
                                        "https://generativelanguage.googleapis.com/v1beta/openai"),
                                env("SNOWTHING_EVAL_EMBEDDING_MODEL", "gemini-embedding-2"),
                                Integer.parseInt(env("SNOWTHING_EVAL_EMBEDDING_DIMENSION", "768")),
                                realKey(),
                                0,
                                30_000,
                                30_000,
                                env(
                                        "SNOWTHING_EVAL_EMBEDDING_QUERY_PREFIX",
                                        "task: search result | query:"),
                                env(
                                        "SNOWTHING_EVAL_EMBEDDING_DOCUMENT_PREFIX",
                                        "title: none | text:"),
                                1));

        @Override
        public String modelId() {
            return delegate.modelId();
        }

        @Override
        public int dimension() {
            return delegate.dimension();
        }

        @Override
        public EmbeddingResult embed(List<String> texts) {
            List<float[]> vectors = new ArrayList<>();
            for (String text : texts) {
                pause();
                vectors.addAll(delegate.embed(List.of(text)).vectors());
            }
            return new EmbeddingResult(vectors, null);
        }

        @Override
        public EmbeddingResult embedQuery(String query) {
            pause();
            return delegate.embedQuery(query);
        }

        private static void pause() {
            try {
                Thread.sleep(PAUSE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * @param ranks 방식별 정답 순위. 상위 5개 밖이면 0
     * @param passed 겹침과 유사도 기준까지 지나 실제로 LLM에 갈 글에 정답이 있는지. 답이 없는 질문은 아무 글도 안 가야 true
     */
    private record Row(
            String type,
            boolean eval,
            boolean answerable,
            Map<String, Integer> ranks,
            Map<String, Boolean> passed) {}

    @Test
    @DisplayName("질문 60개로 세 검색 방식을 비교하고 보고서를 남긴다")
    void compare() throws IOException {
        JsonNode data;
        try (InputStream in = getClass().getResourceAsStream("/ai-answer/retrieval.json")) {
            data =
                    JsonMapper.builder()
                            .build()
                            .readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        load(data.path("posts"));

        List<Row> rows = new ArrayList<>();
        StringBuilder detail = new StringBuilder();
        for (JsonNode question : data.path("questions")) {
            rows.add(run(question, detail));
        }
        boolean real = realKey() != null;
        Files.writeString(REPORT, report(rows, detail, real));

        assertThat(rows).hasSize(60);
        long keywordHits =
                rows.stream()
                        .filter(row -> row.type().equals("같은단어"))
                        .filter(row -> row.ranks().get("키워드") > 0)
                        .count();
        assertThat(keywordHits).as("같은 단어로 묻는 질문은 키워드로 찾는다").isEqualTo(15);
    }

    private void load(JsonNode posts) {
        for (JsonNode post : posts) {
            keyOf.put(
                    writePost(writer, post.path("title").asString(), post.path("body").asString()),
                    post.path("key").asString());
        }
        index();
        for (int i = 0; i < 50 && indexer.refreshMissing(true) > 0; i++) {
            // 벡터가 다 찰 때까지
        }
        assertThat(count(jdbc, "search_embedding")).isEqualTo(count(jdbc, "search_document"));
    }

    private Row run(JsonNode question, StringBuilder detail) {
        String text = question.path("q").asString();
        Set<String> expected = new LinkedHashSet<>();
        question.path("expect").forEach(key -> expected.add(key.asString()));

        List<EvidenceSearchItemResponse> keyword =
                evidence.search(new EvidenceSearchCondition(text, 50, null, null, null)).items();
        HybridItems hybrid = evidence.searchHybrid(text, null, 100);
        Map<String, String> postOf = new HashMap<>();
        hybrid.items().forEach(item -> postOf.put(item.evidenceId(), item.postPublicId()));
        List<String> vector =
                hybrid.similarities().entrySet().stream()
                        .sorted(
                                Map.Entry.<String, Double>comparingByValue()
                                        .reversed()
                                        .thenComparing(Map.Entry.comparingByKey()))
                        .map(entry -> postOf.get(entry.getKey()))
                        .toList();

        Map<String, Integer> ranks = new LinkedHashMap<>();
        ranks.put("키워드", rank(posts(keyword), expected));
        ranks.put("의미", rank(vector, expected));
        ranks.put("하이브리드", rank(posts(hybrid.items()), expected));

        Map<String, Boolean> passed = new LinkedHashMap<>();
        passed.put(
                "키워드",
                passes(retriever.retrieve(text, AiAnswerScope.PUBLIC, writer.getId()), expected));
        passed.put(
                "하이브리드",
                passes(
                        retriever.retrieveHybrid(text, AiAnswerScope.PUBLIC, writer.getId()),
                        expected));

        double expectedSimilarity = 0;
        double otherSimilarity = 0;
        for (Map.Entry<String, Double> entry : hybrid.similarities().entrySet()) {
            if (expected.contains(keyOf.get(postOf.get(entry.getKey())))) {
                expectedSimilarity = Math.max(expectedSimilarity, entry.getValue());
            } else {
                otherSimilarity = Math.max(otherSimilarity, entry.getValue());
            }
        }
        boolean eval = question.path("split").asString().equals("평가");
        detail.append(
                "| %d | %s | %s | %s | %s | %.3f | %.3f |%n"
                        .formatted(
                                question.path("id").asInt(),
                                question.path("type").asString(),
                                question.path("split").asString(),
                                text,
                                expected.isEmpty() ? "답 없음" : ranks.values(),
                                expectedSimilarity,
                                otherSimilarity));
        return new Row(question.path("type").asString(), eval, !expected.isEmpty(), ranks, passed);
    }

    private static List<String> posts(List<EvidenceSearchItemResponse> items) {
        return items.stream().map(EvidenceSearchItemResponse::postPublicId).toList();
    }

    /** 글 단위로 센다. 같은 글의 제목과 본문이 나란히 나와도 한 자리로 본다. */
    private int rank(Collection<String> posts, Set<String> expected) {
        int rank = 0;
        for (String post : new LinkedHashSet<>(posts)) {
            if (++rank > TOP) {
                return 0;
            }
            if (expected.contains(keyOf.get(post))) {
                return rank;
            }
        }
        return 0;
    }

    private boolean passes(List<AnswerEvidence> selected, Set<String> expected) {
        if (expected.isEmpty()) {
            return selected.isEmpty();
        }
        return selected.stream()
                .anyMatch(
                        item ->
                                keyOf.entrySet().stream()
                                        .filter(entry -> item.url().contains(entry.getKey()))
                                        .anyMatch(entry -> expected.contains(entry.getValue())));
    }

    private static String report(List<Row> rows, StringBuilder detail, boolean real) {
        StringBuilder text = new StringBuilder("# 검색 방식 비교\n\n- 임베딩: ");
        text.append(
                real
                        ? env("SNOWTHING_EVAL_EMBEDDING_MODEL", "gemini-embedding-2")
                        : "없음(API 키 없음). 의미와 하이브리드는 미측정");
        for (boolean eval : List.of(false, true)) {
            text.append("\n\n## ").append(eval ? "평가용" : "조정용");
            text.append(
                    "\n\n상위 5개 안에 정답이 든 질문 수\n\n| 종류 | 질문 | 키워드 | 의미 | 하이브리드 |\n|---|---|---|---|---|\n");
            for (String type : List.of("이름", "같은단어", "다른표현", "합계")) {
                List<Row> part = part(rows, eval, type);
                text.append("| ").append(type).append(" | ").append(part.size());
                for (String mode : List.of("키워드", "의미", "하이브리드")) {
                    text.append(" | ")
                            .append(
                                    real || mode.equals("키워드")
                                            ? part.stream()
                                                    .filter(row -> row.ranks().get(mode) > 0)
                                                    .count()
                                            : "미측정");
                }
                text.append(" |\n");
            }
            text.append("\n기준까지 지난 결과\n\n| 종류 | 질문 | 키워드 | 하이브리드 |\n|---|---|---|---|\n");
            for (String type : List.of("합계", "답없음")) {
                List<Row> part = part(rows, eval, type);
                text.append("| ")
                        .append(type.equals("합계") ? "정답이 LLM에 감" : "답이 없어 LLM을 안 부름")
                        .append(" | ")
                        .append(part.size());
                for (String mode : List.of("키워드", "하이브리드")) {
                    text.append(" | ")
                            .append(
                                    real || mode.equals("키워드")
                                            ? part.stream()
                                                    .filter(row -> row.passed().get(mode))
                                                    .count()
                                            : "미측정");
                }
                text.append(" |\n");
            }
        }
        if (!real) {
            text.append("\n아래 표의 의미, 하이브리드 순위와 유사도는 해시 제공자 값이라 결과로 쓰지 않는다.\n");
        }
        return text.append(
                        "\n## 질문별 순위 (키워드, 의미, 하이브리드. 0은 5위 밖)\n\n| 번호 | 종류 | 용도 | 질문 | 순위 | 정답 글 유사도 | 다른 글 최고 유사도 |\n|---|---|---|---|---|---|---|\n")
                .append(detail)
                .toString();
    }

    private static List<Row> part(List<Row> rows, boolean eval, String type) {
        return rows.stream()
                .filter(row -> row.eval() == eval)
                .filter(row -> type.equals("합계") ? row.answerable() : row.type().equals(type))
                .toList();
    }

    private static int count(JdbcTemplate jdbc, String table) {
        return Collections.max(jdbc.queryForList("SELECT COUNT(*) FROM " + table, Integer.class));
    }

    private static String realKey() {
        String key = System.getenv("SNOWTHING_EVAL_EMBEDDING_API_KEY");
        return key == null || key.isBlank() ? null : key;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
