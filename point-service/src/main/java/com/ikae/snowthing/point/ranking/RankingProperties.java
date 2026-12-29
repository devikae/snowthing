package com.ikae.snowthing.point.ranking;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 주간 포인트 랭킹 설정 (IKA-232, 설계 047_point_ranking/01_design.md).
 *
 * @param enabled 레디스 정렬 집합을 쓰는지. false면 레디스를 건드리지 않고 조회는 point_history를 바로 집계한다
 * @param keyPrefix 레디스 키 앞부분. 주 시작일(월요일)을 붙여 {@code point:ranking:weekly:2026-12-14}가 된다. 측정과 테스트는
 *     다른 값을 쓴다
 * @param keyTtl 주 키의 수명. 한 주(7일)에 지난주 조회와 늦게 온 적립을 받을 여유를 더해 15일이다
 * @param rebuildInterval DB에서 이번 주를 다시 만드는 간격. 놓친 갱신은 이 간격 안에 고쳐진다
 * @param maxLimit 한 번에 돌려주는 최대 순위 수
 * @param redisBackoff 레디스가 실패하면 이 시간 동안 레디스를 부르지 않고 DB로 답한다. 매 요청이 명령 제한 시간을 기다리지 않게 한다
 */
@ConfigurationProperties(prefix = "snowthing.point.ranking")
public record RankingProperties(
        boolean enabled,
        String keyPrefix,
        Duration keyTtl,
        Duration rebuildInterval,
        int maxLimit,
        Duration redisBackoff) {

    public static final String DEFAULT_KEY_PREFIX = "point:ranking:weekly:";

    public RankingProperties {
        keyPrefix = keyPrefix == null || keyPrefix.isBlank() ? DEFAULT_KEY_PREFIX : keyPrefix;
        keyTtl = keyTtl != null ? keyTtl : Duration.ofDays(15);
        rebuildInterval = rebuildInterval != null ? rebuildInterval : Duration.ofMinutes(10);
        maxLimit = maxLimit > 0 ? Math.min(maxLimit, 100) : 100;
        redisBackoff = redisBackoff != null ? redisBackoff : Duration.ofSeconds(30);
    }
}
