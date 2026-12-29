package com.ikae.snowthing.domain.aianswer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;

import com.ikae.snowthing.domain.aianswer.dto.AiAnswerRequest;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Reason;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse.Status;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.search.semantic.EmbeddingProvider;
import com.ikae.snowthing.domain.search.semantic.EmbeddingProviderException;
import com.ikae.snowthing.domain.search.semantic.EmbeddingResult;

/** 의미 검색을 켠 AI 답변 (IKA-236). 임베딩은 뜻이 같은 낱말 몇 개만 아는 가짜 제공자다. 연결, 권한, 장애를 보는 테스트이고 검색 품질을 재지 않는다. */
@SpringBootTest(
        properties = {
            "snowthing.ai-answer.enabled=true",
            "snowthing.ai-answer.admin-only=false",
            "snowthing.ai-answer.member-daily-limit=100",
            "snowthing.ai-answer.daily-budget-micro-usd=100000",
            "snowthing.ai-answer.total-timeout=8s",
            "snowthing.search.semantic.enabled=true",
            "spring.datasource.hikari.maximum-pool-size=4",
            "spring.jpa.hibernate.ddl-auto=update"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(AiAnswerHybridIntegrationTest.Config.class)
class AiAnswerHybridIntegrationTest extends AiAnswerTestBase {

    private static final String QUESTION = "팔자로 서서 타도 돼요?";
    private static final String TITLE = "덕스탠스 세팅";

    @Autowired private AiAnswerService service;
    @Autowired private ConceptEmbeddingProvider embeddings;

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        ConceptEmbeddingProvider conceptEmbeddingProvider() {
            return new ConceptEmbeddingProvider();
        }
    }

    /** 같은 묶음의 낱말이 있으면 같은 방향의 벡터를 준다. 아는 낱말이 없으면 0 벡터다. */
    static class ConceptEmbeddingProvider implements EmbeddingProvider {

        private static final List<List<String>> CONCEPTS =
                List.of(List.of("덕스탠스", "팔자"), List.of("왁싱", "달라붙"));

        private final AtomicInteger queryCalls = new AtomicInteger();
        private volatile Duration delay = Duration.ZERO;
        private volatile boolean failing;

        @Override
        public String modelId() {
            return "test-concept";
        }

        @Override
        public int dimension() {
            return CONCEPTS.size();
        }

        @Override
        public EmbeddingResult embed(List<String> texts) {
            List<float[]> vectors = new ArrayList<>();
            for (String text : texts) {
                float[] vector = new float[CONCEPTS.size()];
                for (int i = 0; i < vector.length; i++) {
                    vector[i] = CONCEPTS.get(i).stream().anyMatch(text::contains) ? 1 : 0;
                }
                vectors.add(vector);
            }
            return new EmbeddingResult(vectors, null);
        }

        @Override
        public EmbeddingResult embedQuery(String query) {
            queryCalls.incrementAndGet();
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (failing) {
                throw new EmbeddingProviderException("test failure");
            }
            return embed(List.of(query));
        }
    }

    @BeforeEach
    void resetEmbeddings() {
        embeddings.queryCalls.set(0);
        embeddings.delay = Duration.ZERO;
        embeddings.failing = false;
    }

    @Test
    @DisplayName("겹치는 글자가 없어도 뜻이 같은 글을 찾아 답한다")
    void findsByMeaning() {
        String duck = indexedPost(writer, TITLE, "덕스탠스는 양발 끝을 바깥으로 벌립니다. AAA");
        indexedPost(writer, "보드 왁싱", "왁싱은 자주 합니다. BBB");

        AiAnswerResponse response = ask(other, QUESTION, "PUBLIC");

        assertThat(response.reason()).isNull();
        assertThat(response.status()).isEqualTo(Status.ANSWERED);
        assertThat(response.sources().getFirst().url()).contains(duck);
        assertThat(PRIMARY.sentText()).contains("AAA").doesNotContain("BBB");
    }

    @Test
    @DisplayName("벡터가 남아 있어도 삭제, 숨김 글은 LLM에 가지 않는다")
    void vectorsRespectVisibility() {
        String deleted = indexedPost(writer, TITLE, "덕스탠스 삭제된내용111");
        String hidden = indexedPost(writer, TITLE, "덕스탠스 숨긴내용222");
        delete(writer, deleted);
        hide(hidden);

        AiAnswerResponse response = ask(other, QUESTION, "PUBLIC");

        assertThat(response.reason()).isEqualTo(Reason.NO_RESULT);
        assertThat(PRIMARY.calls()).isZero();
    }

    @Test
    @DisplayName("내 글 범위에서는 의미 검색도 내가 쓴 글과 내 스크랩만 찾는다")
    void mineIsLimitedInVectorSearch() {
        indexedPost(writer, TITLE, "덕스탠스 남의글AAA");
        String scrapped = indexedPost(writer, TITLE, "덕스탠스 스크랩BBB");
        indexedPost(other, TITLE, "덕스탠스 내글CCC");
        scrap(other, scrapped);

        ask(other, QUESTION, "MINE");
        assertThat(PRIMARY.sentText()).contains("BBB", "CCC").doesNotContain("AAA");

        PRIMARY.reset();
        assertThat(ask(admin, QUESTION, "MINE").reason()).isEqualTo(Reason.NO_RESULT);
        assertThat(PRIMARY.calls()).isZero();
    }

    @Test
    @DisplayName("글자도 뜻도 멀면 LLM을 부르지 않는다")
    void unrelatedQuestionStopsBeforeLlm() {
        indexedPost(writer, TITLE, "덕스탠스는 양발 끝을 바깥으로 벌립니다.");

        AiAnswerResponse response = ask(other, "김치찌개 끓이는 방법", "PUBLIC");

        assertThat(response.reason()).isEqualTo(Reason.NO_RESULT);
        assertThat(PRIMARY.calls()).isZero();
    }

    @Test
    @DisplayName("같은 질문은 표기가 조금 달라도 임베딩 서비스를 한 번만 부른다")
    void cachesQueryEmbedding() {
        indexedPost(other, TITLE, "덕스탠스는 양발 끝을 바깥으로 벌립니다.");

        ask(other, QUESTION, "MINE");
        ask(other, " 팔자로  서서 타도 돼요 ", "MINE");

        assertThat(PRIMARY.calls()).isEqualTo(2);
        assertThat(embeddings.queryCalls).hasValue(1);
    }

    @Test
    @DisplayName("임베딩 서비스가 실패하면 키워드로 찾은 글로 답한다")
    void fallsBackToKeyword() {
        indexedPost(writer, TITLE, "덕스탠스 각도는 앞발 15도입니다.");
        embeddings.failing = true;

        assertThat(ask(other, "덕스탠스 각도", "PUBLIC").status()).isEqualTo(Status.ANSWERED);
        assertThat(ask(other, QUESTION, "PUBLIC").reason()).isEqualTo(Reason.NO_RESULT);
    }

    @Test
    @DisplayName("임베딩 서비스가 느려도 요청 스레드는 바로 풀려난다")
    void slowEmbeddingDoesNotHoldRequestThread() {
        indexedPost(writer, TITLE, "덕스탠스는 양발 끝을 바깥으로 벌립니다.");
        embeddings.delay = Duration.ofMillis(1_200);
        long startedAt = System.nanoTime();

        CompletableFuture<AiAnswerResponse> future =
                service.answer(new AiAnswerRequest(QUESTION, "PUBLIC"), details(other));

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
                .isLessThan(Duration.ofMillis(1_000));
        assertThat(future.join().status()).isEqualTo(Status.ANSWERED);
    }

    private AiAnswerResponse ask(Member member, String question, String scope) {
        return service.answer(new AiAnswerRequest(question, scope), details(member)).join();
    }
}
