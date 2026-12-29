package com.ikae.snowthing.domain.search.semantic;

import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 질문 벡터 보관 (IKA-236). 같은 질문이면 외부 임베딩 서비스를 다시 부르지 않는다.
 *
 * <p>벡터는 질문 글자와 모델로만 정해지고 회원이나 글 내용이 들어가지 않는다. 그래서 회원끼리 나눠 써도 되고, 글이 바뀌어도 버릴 필요가 없다. Redis가 실패하면 캐시
 * 없이 진행한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QueryEmbeddingCache {

    static final Duration TTL = Duration.ofHours(24);

    private final StringRedisTemplate redis;

    public Optional<float[]> find(EmbeddingProvider provider, String query) {
        try {
            String value = redis.opsForValue().get(key(provider, query));
            if (value == null) {
                return Optional.empty();
            }
            float[] vector = VectorMath.fromBytes(Base64.getDecoder().decode(value));
            return vector.length == provider.dimension() ? Optional.of(vector) : Optional.empty();
        } catch (RuntimeException e) {
            log.warn("query embedding cache read failed: error={}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public void put(EmbeddingProvider provider, String query, float[] vector) {
        try {
            redis.opsForValue()
                    .set(
                            key(provider, query),
                            Base64.getEncoder().encodeToString(VectorMath.toBytes(vector)),
                            TTL);
        } catch (RuntimeException e) {
            log.warn("query embedding cache write failed: error={}", e.getClass().getSimpleName());
        }
    }

    private static String key(EmbeddingProvider provider, String query) {
        return "snowthing:query-embedding:"
                + provider.modelId()
                + ":"
                + QueryNormalizer.sha256(query);
    }
}
