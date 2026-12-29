package com.ikae.snowthing.point.ranking;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * 주간 랭킹 정렬 집합 (IKA-232, ADR-4701). 키는 주마다 하나다.
 *
 * <ul>
 *   <li>{@code {prefix}{월요일}}: 정렬 집합. 멤버는 회원 번호 문자열, 점수는 {@link RankingScore}.
 *   <li>{@code {prefix}{월요일}:built}: DB에서 다시 만든 적이 있다는 표시. 없으면 키가 비어 있어도 "아무도 없음"인지 "아직 안 만듦"인지 몰라
 *       DB로 답한다.
 * </ul>
 *
 * <p>적립 반영은 Lua 스크립트 하나(ZSCORE → 계산 → ZADD → EXPIRE)라 같은 회원의 두 적립이 동시에 와도 서로 덮어쓰지 않는다.
 */
public class WeeklyRankingRedisStore {

    /**
     * KEYS[1] 주 키. ARGV[1] 회원 번호, ARGV[2] 더할 점수, ARGV[3] 이 적립의 주 안 초, ARGV[4] 수명(초).
     *
     * <p>닿은 시각은 기존 값과 이번 적립 중 늦은 쪽이다. 늦게 처리된 옛 사건이 닿은 시각을 앞당기지 않게 한다(DB 재구성의 MAX(occurred_at)과 같다).
     */
    static final String ADD_SCRIPT =
            """
            local scale = 1000000
            local current = redis.call('ZSCORE', KEYS[1], ARGV[1])
            local points = 0
            local reached = tonumber(ARGV[3])
            if current then
              current = tonumber(current)
              points = math.floor(current / scale)
              local previous = scale - 1 - (current - points * scale)
              if previous > reached then
                reached = previous
              end
            end
            points = points + tonumber(ARGV[2])
            -- Lua 5.1은 숫자를 인자로 넘길 때 유효숫자 14자리로 바꾼다. 정수 그대로 넘기려고 직접 글자로 만든다.
            local score = string.format('%.0f', points * scale + (scale - 1 - reached))
            redis.call('ZADD', KEYS[1], score, ARGV[1])
            redis.call('EXPIRE', KEYS[1], ARGV[4])
            return points
            """;

    private static final int REPLACE_BATCH = 1_000;

    private final StringRedisTemplate redis;
    private final String prefix;
    private final Duration ttl;
    private final DefaultRedisScript<Long> addScript;

    public WeeklyRankingRedisStore(StringRedisTemplate redis, String prefix, Duration ttl) {
        this.redis = redis;
        this.prefix = prefix;
        this.ttl = ttl;
        this.addScript = new DefaultRedisScript<>(ADD_SCRIPT, Long.class);
    }

    String key(RankingWeek week) {
        return prefix + week.start();
    }

    String builtKey(RankingWeek week) {
        return key(week) + ":built";
    }

    /** 적립 한 건을 더한다. 돌려주는 값은 더한 뒤 이번 주 포인트다. */
    public long add(RankingWeek week, long memberId, long amount, long reachedSeconds) {
        Long points =
                redis.execute(
                        addScript,
                        List.of(key(week)),
                        Long.toString(memberId),
                        Long.toString(amount),
                        Long.toString(reachedSeconds),
                        Long.toString(ttl.toSeconds()));
        return points == null ? 0 : points;
    }

    /**
     * DB 집계로 한 주를 통째로 바꾼다. 임시 키에 다 쓴 뒤 RENAME으로 바꿔 끼워, 읽는 쪽이 반쯤 만든 집합을 보지 않게 한다.
     *
     * <p>RENAME 직전까지 원래 키에 반영된 적립은 사라질 수 있다(DB를 읽은 뒤 커밋된 적립). 그 몫은 다음 재구성에서 돌아온다. 설계 01_design.md
     * "재구성과 겹치는 적립".
     */
    public void replace(RankingWeek week, List<MemberTotal> totals) {
        String key = key(week);
        if (totals.isEmpty()) {
            redis.delete(key);
        } else {
            String temporary = key + ":rebuild:" + UUID.randomUUID();
            try {
                for (int from = 0; from < totals.size(); from += REPLACE_BATCH) {
                    Set<TypedTuple<String>> batch = new HashSet<>();
                    for (MemberTotal total :
                            totals.subList(from, Math.min(from + REPLACE_BATCH, totals.size()))) {
                        batch.add(
                                new DefaultTypedTuple<>(
                                        Long.toString(total.memberId()),
                                        RankingScore.encode(
                                                total.points(), total.reachedSeconds())));
                    }
                    redis.opsForZSet().add(temporary, batch);
                }
                redis.expire(temporary, ttl);
                redis.rename(temporary, key);
            } finally {
                // RENAME에 성공했으면 임시 키는 이미 없다. 중간에 실패했으면 남은 임시 키를 지운다.
                redis.delete(temporary);
            }
        }
        redis.opsForValue().set(builtKey(week), "1", ttl);
    }

    public boolean built(RankingWeek week) {
        return Boolean.TRUE.equals(redis.hasKey(builtKey(week)));
    }

    /** 위에서 limit명. 정렬 집합 순서(큰 점수부터)를 그대로 따른다. 점수가 같은 회원끼리는 회원 번호 오름차순으로 다시 놓는다. */
    public List<MemberTotal> top(RankingWeek week, int limit) {
        Set<TypedTuple<String>> tuples =
                redis.opsForZSet().reverseRangeWithScores(key(week), 0, limit - 1L);
        List<MemberTotal> totals = new ArrayList<>();
        if (tuples == null) {
            return totals;
        }
        for (TypedTuple<String> tuple : tuples) {
            totals.add(decode(Long.parseLong(tuple.getValue()), tuple.getScore()));
        }
        totals.sort((a, b) -> a.ranksBefore(b) ? -1 : b.ranksBefore(a) ? 1 : 0);
        return totals;
    }

    public Optional<MemberTotal> total(RankingWeek week, long memberId) {
        Double score = redis.opsForZSet().score(key(week), Long.toString(memberId));
        return score == null ? Optional.empty() : Optional.of(decode(memberId, score));
    }

    /** 이 회원보다 점수가 큰 회원 수 + 1. 점수가 같은 회원은 같은 등수다. */
    public long rankOf(RankingWeek week, MemberTotal total) {
        // 점수는 정수라 "이 점수보다 큰"은 "이 점수 + 1 이상"이다.
        double score = RankingScore.encode(total.points(), total.reachedSeconds());
        Long ahead = redis.opsForZSet().count(key(week), score + 1, Double.POSITIVE_INFINITY);
        return (ahead == null ? 0 : ahead) + 1;
    }

    private static MemberTotal decode(long memberId, double score) {
        return new MemberTotal(
                memberId, RankingScore.points(score), RankingScore.reachedSeconds(score));
    }
}
