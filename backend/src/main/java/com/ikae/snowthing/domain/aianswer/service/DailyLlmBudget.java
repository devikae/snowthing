package com.ikae.snowthing.domain.aianswer.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 서비스 전체의 하루 LLM 비용 상한과 회원별 하루 토큰 상한. 비용 단위는 100만분의 1달러, 날짜는 KST다.
 *
 * <p>쓴 뒤에 더하면 동시에 온 요청이 모두 "아직 남았다"고 보고 상한을 넘는다. 그래서 호출 전에 최대 비용을 먼저 더하고, 끝나면 남은 만큼 뺀다. INCRBY는 더한
 * 뒤의 값을 돌려주므로 요청마다 자기 몫까지 더한 합계를 보고 판단한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DailyLlmBudget {

    enum Decision {
        RESERVED,
        EXCEEDED,
        UNAVAILABLE
    }

    /**
     * @param key 예약한 날의 키. 자정을 넘겨 정산해도 예약한 날에서 뺀다
     */
    record Reservation(Decision decision, String key, long amount) {}

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String KEY_PREFIX = "snowthing:ai-answer:budget:";
    private static final String TOKEN_KEY_PREFIX = "snowthing:ai-answer:tokens:";
    private static final Duration KEY_TTL = Duration.ofDays(2);

    private final StringRedisTemplate redis;
    private final AiAnswerProperties properties;
    private final Clock clock;

    String todayKey() {
        return KEY_PREFIX + LocalDate.now(clock.withZone(KST));
    }

    String memberTokenKey(long memberId) {
        return TOKEN_KEY_PREFIX + memberId + ":" + LocalDate.now(clock.withZone(KST));
    }

    /** 상한을 확인할 수 없으면(Redis 장애) UNAVAILABLE이다. 호출한 쪽은 LLM을 부르지 않는다. */
    Reservation reserve(long amount) {
        return reserve(todayKey(), amount, properties.dailyBudgetMicroUsd());
    }

    /** 회원 한 명의 하루 토큰 상한. 비용과 같은 방식으로 최대 토큰을 먼저 더하고 끝나면 남은 만큼 뺀다. */
    Reservation reserveTokens(long memberId, boolean admin, long tokens) {
        return reserve(
                memberTokenKey(memberId),
                tokens,
                admin ? properties.adminDailyTokens() : properties.memberDailyTokens());
    }

    private Reservation reserve(String key, long amount, long limit) {
        try {
            Long total = redis.opsForValue().increment(key, amount);
            redis.expire(key, KEY_TTL);
            if (total == null) {
                return new Reservation(Decision.UNAVAILABLE, key, 0);
            }
            if (total > limit) {
                redis.opsForValue().decrement(key, amount);
                return new Reservation(Decision.EXCEEDED, key, 0);
            }
            return new Reservation(Decision.RESERVED, key, amount);
        } catch (RuntimeException e) {
            log.warn("ai answer budget unavailable: error={}", e.getClass().getSimpleName());
            return new Reservation(Decision.UNAVAILABLE, key, 0);
        }
    }

    /** 예약분과 실제 비용의 차이를 돌려준다. 실패하면 예약분이 남아 상한에 일찍 닿을 뿐이다. */
    void settle(Reservation reservation, long actual) {
        long unused = reservation.amount() - actual;
        if (unused == 0) {
            return;
        }
        try {
            redis.opsForValue().decrement(reservation.key(), unused);
        } catch (RuntimeException e) {
            log.warn("ai answer budget settle failed: error={}", e.getClass().getSimpleName());
        }
    }
}
