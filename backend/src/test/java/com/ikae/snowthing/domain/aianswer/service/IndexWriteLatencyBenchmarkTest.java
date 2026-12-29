package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import com.ikae.snowthing.domain.search.semantic.EmbeddingProvider;
import com.ikae.snowthing.domain.search.semantic.EmbeddingResult;
import com.ikae.snowthing.domain.search.semantic.HashingEmbeddingProvider;

/**
 * 색인을 언제 하느냐에 따라 글 수정이 얼마나 늦어지는지 잰다 (IKA-236). 로컬 측정이고 운영 수치가 아니다. 결과는
 * build/ai-index-write-latency.md.
 *
 * <p>임베딩 서비스 호출은 100ms 걸린다고 가정해 그만큼 쉰다. 세 방식 모두 같은 색인 코드를 쓰고 부르는 시점만 다르다.
 */
@Tag("benchmark")
@SpringBootTest(properties = "snowthing.search.semantic.enabled=true")
@Import(IndexWriteLatencyBenchmarkTest.Config.class)
class IndexWriteLatencyBenchmarkTest extends AiAnswerTestBase {

    private static final int WARM_UP = 20;
    private static final int COUNT = 100;
    private static final long EMBEDDING_MILLIS = 100;

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        EmbeddingProvider slowProvider() {
            return new HashingEmbeddingProvider() {
                @Override
                public EmbeddingResult embed(List<String> texts) {
                    try {
                        Thread.sleep(EMBEDDING_MILLIS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return super.embed(texts);
                }
            };
        }
    }

    @Test
    @DisplayName("글 수정 100번: 같은 트랜잭션에서 색인, 커밋 뒤 이어서 색인, Outbox에 적기만")
    void compare() throws Exception {
        String publicId = indexedPost(writer, "쓰기 지연 측정", "본문");

        Map<String, List<Long>> results = new LinkedHashMap<>();
        results.put(
                "같은 트랜잭션에서 색인",
                measure(
                        i ->
                                transactions.executeWithoutResult(
                                        status -> {
                                            edit(writer, publicId, "쓰기 지연 측정", "동기 본문 " + i);
                                            processor.processBatch();
                                        })));
        results.put(
                "커밋 뒤 같은 요청에서 색인",
                measure(
                        i -> {
                            edit(writer, publicId, "쓰기 지연 측정", "커밋 뒤 본문 " + i);
                            processor.processBatch();
                        }));
        results.put(
                "Outbox에 적기만 함", measure(i -> edit(writer, publicId, "쓰기 지연 측정", "아웃박스 본문 " + i)));

        StringBuilder text =
                new StringBuilder("# 색인 방식별 글 수정 시간 (로컬)\n\n- 방식마다 ")
                        .append(COUNT)
                        .append("번, 임베딩 호출은 ")
                        .append(EMBEDDING_MILLIS)
                        .append("ms로 가정\n\n| 방식 | p50 (ms) | p95 (ms) |\n|---|---|---|\n");
        results.forEach(
                (name, values) ->
                        text.append(
                                "| %s | %d | %d |%n"
                                        .formatted(name, at(values, 0.5), at(values, 0.95))));
        Files.writeString(Path.of("build", "ai-index-write-latency.md"), text);

        assertThat(at(results.get("Outbox에 적기만 함"), 0.5))
                .isLessThan(at(results.get("커밋 뒤 같은 요청에서 색인"), 0.5));
    }

    private static List<Long> measure(IntConsumer write) {
        List<Long> millis = new ArrayList<>();
        for (int i = 0; i < WARM_UP + COUNT; i++) {
            long startedAt = System.nanoTime();
            write.accept(i);
            if (i >= WARM_UP) {
                millis.add((System.nanoTime() - startedAt) / 1_000_000);
            }
        }
        return millis.stream().sorted().toList();
    }

    private static long at(List<Long> sorted, double rank) {
        return sorted.get((int) Math.ceil(rank * sorted.size()) - 1);
    }
}
