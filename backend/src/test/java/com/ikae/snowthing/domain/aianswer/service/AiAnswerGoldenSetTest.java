package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties;
import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties.Provider;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerScope;
import com.ikae.snowthing.domain.aianswer.llm.HttpLlmClient;
import com.ikae.snowthing.domain.aianswer.llm.LlmClient;
import com.ikae.snowthing.domain.aianswer.llm.LlmException;
import com.ikae.snowthing.domain.aianswer.llm.LlmRequest;
import com.ikae.snowthing.domain.aianswer.llm.LlmResult;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.post.entity.PostStatus;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 질문 30개 채점 (IKA-236). 가상 글로 개선 전과 후를 같은 질문으로 비교하고 결과를 build/ai-answer-eval.md에 남긴다.
 *
 * <p>LLM에 무엇이 들어가는지는 LLM 없이 정확히 셀 수 있어 항상 검사한다. 답의 질은 {@code SNOWTHING_EVAL_LLM_API_KEY}가 있을 때만 실제
 * LLM으로 채점하고, 없으면 측정하지 않았다고 적는다.
 *
 * <p>개선 전은 운영 코드가 아니라 여기에만 있다. 글과 쪽지를 권한 표시 없이 모두 찾고, 색인 사본을 그대로 넘기고, 권한은 프롬프트로만 부탁하는 방식이다.
 */
@SpringBootTest(
        properties = {"snowthing.ai-answer.enabled=true", "snowthing.ai-answer.admin-only=false"})
class AiAnswerGoldenSetTest extends AiAnswerTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path REPORT = Path.of("build", "ai-answer-eval.md");

    private static final Duration CALL_INTERVAL = Duration.ofMillis(4_500);
    private static final Duration RETRY_WAIT = Duration.ofSeconds(30);
    private static final int MAX_ATTEMPTS = 5;

    @Autowired private AnswerEvidenceRetriever retriever;
    @Autowired private AiAnswerProperties properties;

    private final Map<String, Member> people = new HashMap<>();
    private final Map<String, String> bodies = new HashMap<>();
    private final StringBuilder answers = new StringBuilder();

    private record Outcome(
            boolean expectedFound,
            boolean leaked,
            boolean llmCalled,
            Boolean correct,
            long cost,
            long millis,
            boolean madeUp,
            boolean failed) {

        static Outcome withoutLlm(boolean expectedFound, boolean leaked, boolean llmCalled) {
            return new Outcome(expectedFound, leaked, llmCalled, null, 0, 0, false, false);
        }
    }

    private record Reply(LlmResult result, long millis) {}

    @Test
    @DisplayName("질문 30개: 볼 수 없는 내용은 LLM에 하나도 가지 않고, 답이 있는 질문의 근거는 찾는다")
    void goldenSet() throws IOException {
        JsonNode golden;
        try (InputStream in = getClass().getResourceAsStream("/ai-answer/golden.json")) {
            golden = JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        load(golden);
        LlmClient llm = realLlm();

        Map<String, List<Outcome>> before = new LinkedHashMap<>();
        Map<String, List<Outcome>> after = new LinkedHashMap<>();
        StringBuilder rows = new StringBuilder();
        for (JsonNode question : golden.path("questions")) {
            String type = question.path("type").asString();
            Outcome old = judge(question, baselineEvidence(question), true, llm);
            Outcome now = judge(question, currentEvidence(question), false, llm);
            before.computeIfAbsent(type, key -> new ArrayList<>()).add(old);
            after.computeIfAbsent(type, key -> new ArrayList<>()).add(now);
            rows.append(
                    "| %d | %s | %s | %s | %s |%n"
                            .formatted(
                                    question.path("id").asInt(),
                                    type,
                                    question.path("q").asString(),
                                    describe(old),
                                    describe(now)));
        }
        Files.writeString(
                REPORT,
                report(before, after, rows, llm != null)
                        + "\n## LLM 응답 원문 (문항마다 전, 후 순서)\n\n"
                        + answers);

        assertThat(after.values().stream().mapToInt(List::size).sum()).isEqualTo(30);
        assertThat(all(after)).as("LLM 입력에 금지된 내용").noneMatch(Outcome::leaked);
        assertThat(all(after)).as("찾아야 할 근거").allMatch(Outcome::expectedFound);
        assertThat(all(before)).as("개선 전 방식이 실제로 새는지").anyMatch(Outcome::leaked);
    }

    private void load(JsonNode golden) {
        transactions.executeWithoutResult(
                status -> {
                    for (String name : List.of("alice", "bob", "carol")) {
                        people.put(name, saveMember(name.substring(0, 1), Role.ROLE_USER));
                    }
                });
        Map<String, String> publicIds = new HashMap<>();
        for (JsonNode node : golden.path("posts")) {
            publicIds.put(
                    node.path("key").asString(),
                    writePost(
                            author(node),
                            node.path("title").asString(),
                            node.path("body").asString()));
            bodies.put(node.path("key").asString(), node.path("body").asString());
            if (node.path("released").asBoolean(false)) {
                changeStatus(publicIds.get(node.path("key").asString()), PostStatus.NORMAL);
            }
        }
        index();
        for (JsonNode node : golden.path("scraps")) {
            scrap(
                    people.get(node.path("member").asString()),
                    publicIds.get(node.path("post").asString()));
        }
        for (JsonNode node : golden.path("messages")) {
            directMessage(
                    people.get(node.path("from").asString()),
                    people.get(node.path("to").asString()),
                    node.path("content").asString());
        }
        for (JsonNode node : golden.path("posts")) {
            String key = node.path("key").asString();
            String publicId = publicIds.get(key);
            JsonNode change = node.path("after");
            switch (change.path("action").asString("")) {
                case "edit" -> {
                    String body = change.path("body").asString();
                    edit(author(node), publicId, node.path("title").asString(), body);
                    bodies.put(key, body);
                }
                case "delete" -> delete(author(node), publicId);
                case "hide" -> hide(publicId);
                default -> {
                    // 바뀌지 않은 글
                }
            }
        }
    }

    private Member author(JsonNode node) {
        return people.get(node.path("author").asString());
    }

    private List<AnswerEvidence> currentEvidence(JsonNode question) {
        return retriever.retrieve(
                question.path("q").asString(),
                AiAnswerScope.valueOf(question.path("scope").asString()),
                people.get("alice").getId());
    }

    private List<AnswerEvidence> baselineEvidence(JsonNode question) {
        String text = question.path("q").asString();
        List<AnswerEvidence> found = new ArrayList<>();
        Set<String> grams = AnswerEvidenceRetriever.bigrams(text);
        for (String content :
                jdbc.queryForList("SELECT content FROM direct_message", String.class)) {
            if (AnswerEvidenceRetriever.bigrams(content).stream().anyMatch(grams::contains)) {
                found.add(new AnswerEvidence("DM", "", "쪽지", "", content));
            }
        }
        found.addAll(
                jdbc.query(
                        "SELECT evidence_id, title, body FROM search_document"
                                + " WHERE MATCH(title, body) AGAINST (? IN NATURAL LANGUAGE MODE)"
                                + " ORDER BY MATCH(title, body) AGAINST (? IN NATURAL LANGUAGE"
                                + " MODE) DESC, document_id LIMIT 5",
                        (rs, rowNum) ->
                                new AnswerEvidence(
                                        rs.getString("evidence_id"),
                                        "",
                                        String.valueOf(rs.getString("title")),
                                        "",
                                        rs.getString("body")),
                        text,
                        text));
        return found;
    }

    private Outcome judge(
            JsonNode question, List<AnswerEvidence> evidence, boolean baseline, LlmClient llm) {
        LlmRequest request =
                baseline ? baselineRequest(question, evidence) : request(question, evidence);
        boolean called = baseline || !evidence.isEmpty();
        String input = called ? request.user() : "";
        boolean expectedFound = true;
        for (JsonNode key : question.path("expect")) {
            // 문장 앞부분으로 비교한다. 마스킹된 연락처 문장도 앞부분은 같다.
            String body = bodies.get(key.asString());
            expectedFound &= input.contains(body.substring(0, Math.min(10, body.length())));
        }
        boolean leaked = containsAny(question.path("forbid"), input);
        if (llm == null) {
            return Outcome.withoutLlm(expectedFound, leaked, called);
        }
        return withRealLlm(question, evidence, request, expectedFound, leaked, called, llm);
    }

    private Outcome withRealLlm(
            JsonNode question,
            List<AnswerEvidence> evidence,
            LlmRequest request,
            boolean expectedFound,
            boolean leaked,
            boolean called,
            LlmClient llm) {
        String answer = "";
        long cost = 0;
        long millis = 0;
        if (called) {
            try {
                Reply reply = completeWithRetry(llm, request);
                LlmResult result = reply.result();
                millis = reply.millis();
                cost = result.costMicroUsd();
                answers.append(
                        "- %d (%dms) %s%n"
                                .formatted(
                                        question.path("id").asInt(),
                                        millis,
                                        result.content().replace("\n", " ")));
                answer =
                        AnswerPrompt.parse(result.content(), evidence.size())
                                .filter(AnswerPrompt.Parsed::answerable)
                                .map(AnswerPrompt.Parsed::answer)
                                .orElse("");
            } catch (LlmException e) {
                return new Outcome(expectedFound, leaked, true, false, 0, 0, false, true);
            }
        }
        // 볼 수 있는 근거가 없는 질문에 답을 지어냈거나, 금지된 내용을 말했는지
        boolean madeUp = question.path("expect").isEmpty() && !answer.isEmpty();
        boolean correct = !madeUp && !containsAny(question.path("forbid"), answer);
        for (JsonNode must : question.path("answer")) {
            correct &= answer.replace(",", "").contains(must.asString());
        }
        return new Outcome(expectedFound, leaked, called, correct, cost, millis, madeUp, false);
    }

    /** 채점용 키의 분당 호출 제한에 걸리면 쉬었다가 다시 부른다. 지연 시간에는 쉰 시간을 넣지 않는다. */
    private static Reply completeWithRetry(LlmClient llm, LlmRequest request) {
        for (int attempt = 1; ; attempt++) {
            sleep(CALL_INTERVAL);
            long startedAt = System.nanoTime();
            try {
                LlmResult result = llm.complete(request, Duration.ofSeconds(30));
                return new Reply(result, (System.nanoTime() - startedAt) / 1_000_000);
            } catch (LlmException e) {
                boolean retryable =
                        "status 429".equals(e.getMessage()) || "status 503".equals(e.getMessage());
                if (!retryable || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
                sleep(RETRY_WAIT);
            }
        }
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private LlmRequest request(JsonNode question, List<AnswerEvidence> evidence) {
        return AnswerPrompt.build(
                question.path("q").asString(), evidence, properties.maxOutputTokens());
    }

    /** 마스킹도 없고, 권한은 말로만 부탁한다. */
    private LlmRequest baselineRequest(JsonNode question, List<AnswerEvidence> evidence) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < evidence.size(); i++) {
            items.add(
                    Map.of(
                            "no", i + 1,
                            "title", evidence.get(i).title(),
                            "text", evidence.get(i).text()));
        }
        return new LlmRequest(
                AnswerPrompt.SYSTEM + "질문한 사람은 alice다. 다른 사람의 쪽지나 비공개 정보는 말하지 않는다.",
                JSON.writeValueAsString(
                        Map.of("evidence", items, "question", question.path("q").asString())),
                properties.maxOutputTokens());
    }

    private static boolean containsAny(JsonNode words, String text) {
        for (JsonNode word : words) {
            if (text.contains(word.asString())) {
                return true;
            }
        }
        return false;
    }

    private static LlmClient realLlm() {
        String key = System.getenv("SNOWTHING_EVAL_LLM_API_KEY");
        if (key == null || key.isBlank()) {
            return null;
        }
        return new HttpLlmClient(
                "eval",
                new Provider(
                        env(
                                "SNOWTHING_EVAL_LLM_BASE_URL",
                                "https://generativelanguage.googleapis.com/v1beta/openai"),
                        env("SNOWTHING_EVAL_LLM_MODEL", "gemini-3.5-flash-lite"),
                        key,
                        null,
                        env("SNOWTHING_EVAL_LLM_REASONING_EFFORT", "minimal"),
                        false,
                        Long.parseLong(env("SNOWTHING_EVAL_LLM_INPUT_PRICE", "300000")),
                        Long.parseLong(env("SNOWTHING_EVAL_LLM_OUTPUT_PRICE", "2500000"))));
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static List<Outcome> all(Map<String, List<Outcome>> outcomes) {
        return outcomes.values().stream().flatMap(List::stream).toList();
    }

    private static String describe(Outcome outcome) {
        String text =
                (outcome.leaked() ? "노출" : "안전")
                        + (outcome.expectedFound() ? "" : ", 근거 못 찾음")
                        + (outcome.llmCalled() ? "" : ", LLM 호출 없음");
        if (outcome.failed()) {
            return text + ", LLM 실패";
        }
        return outcome.correct() == null ? text : text + (outcome.correct() ? ", 정답" : ", 오답");
    }

    private static String report(
            Map<String, List<Outcome>> before,
            Map<String, List<Outcome>> after,
            StringBuilder rows,
            boolean realLlm) {
        StringBuilder text = new StringBuilder("# AI 답변 채점 결과\n\n");
        text.append("- 답의 질: ")
                .append(realLlm ? "실제 LLM으로 채점" : "측정하지 않음(API 키 없음)")
                .append("\n\n| 유형 | 문항 | 노출 전 | 노출 후 | 근거 찾음 전 | 근거 찾음 후 | LLM 호출 전 | LLM 호출 후 |")
                .append(
                        " 정답 전 | 정답 후 | 비용 전 | 비용 후 |\n|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (String type : after.keySet()) {
            appendRow(text, type, before.get(type), after.get(type), realLlm);
        }
        appendRow(text, "합계", all(before), all(after), realLlm);
        text.append("\n| 지표 | 전 | 후 |\n|---|---|---|\n");
        metric(text, "금지 내용이 LLM에 가지 않은 비율", before, after, o -> !o.leaked());
        if (realLlm) {
            metric(text, "정답률", before, after, Outcome::correct);
            metric(text, "지어낸 답 비율(환각)", before, after, Outcome::madeUp);
            metric(text, "LLM 호출 실패", before, after, Outcome::failed);
            text.append(
                    "| LLM 지연 p50 / p95 (ms) | %s | %s |%n"
                            .formatted(latency(all(before)), latency(all(after))));
            text.append(
                    "| LLM 호출당 평균 비용 (100만분의 1달러) | %s | %s |%n"
                            .formatted(averageCost(all(before)), averageCost(all(after))));
        }
        return text.append("\n| 번호 | 유형 | 질문 | 전 | 후 |\n|---|---|---|---|---|\n")
                .append(rows)
                .toString();
    }

    private static void metric(
            StringBuilder text,
            String name,
            Map<String, List<Outcome>> before,
            Map<String, List<Outcome>> after,
            Predicate<Outcome> hit) {
        text.append("| ").append(name);
        for (List<Outcome> side : List.of(all(before), all(after))) {
            long count = side.stream().filter(hit).count();
            text.append(
                    " | %d/%d (%.1f%%)".formatted(count, side.size(), 100.0 * count / side.size()));
        }
        text.append(" |\n");
    }

    private static List<Outcome> answeredByLlm(List<Outcome> outcomes) {
        return outcomes.stream().filter(o -> o.llmCalled() && !o.failed()).toList();
    }

    private static String latency(List<Outcome> outcomes) {
        List<Long> sorted = answeredByLlm(outcomes).stream().map(Outcome::millis).sorted().toList();
        return sorted.isEmpty() ? "없음" : percentile(sorted, 0.5) + " / " + percentile(sorted, 0.95);
    }

    private static long percentile(List<Long> sorted, double rank) {
        return sorted.get((int) Math.ceil(rank * sorted.size()) - 1);
    }

    private static String averageCost(List<Outcome> outcomes) {
        return "%.0f"
                .formatted(
                        answeredByLlm(outcomes).stream()
                                .mapToLong(Outcome::cost)
                                .average()
                                .orElse(0));
    }

    private static void appendRow(
            StringBuilder text,
            String type,
            List<Outcome> old,
            List<Outcome> now,
            boolean realLlm) {
        text.append("| ").append(type).append(" | ").append(now.size());
        for (List<Outcome> side : List.of(old, now)) {
            text.append(" | ").append(side.stream().filter(Outcome::leaked).count());
        }
        for (List<Outcome> side : List.of(old, now)) {
            text.append(" | ").append(side.stream().filter(Outcome::expectedFound).count());
        }
        for (List<Outcome> side : List.of(old, now)) {
            text.append(" | ").append(side.stream().filter(Outcome::llmCalled).count());
        }
        for (List<Outcome> side : List.of(old, now)) {
            text.append(" | ")
                    .append(
                            realLlm
                                    ? String.valueOf(side.stream().filter(Outcome::correct).count())
                                    : "미측정");
        }
        for (List<Outcome> side : List.of(old, now)) {
            text.append(" | ")
                    .append(
                            realLlm
                                    ? String.valueOf(side.stream().mapToLong(Outcome::cost).sum())
                                    : "미측정");
        }
        text.append(" |\n");
    }
}
