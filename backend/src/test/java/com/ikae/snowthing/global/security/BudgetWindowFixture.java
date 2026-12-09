package com.ikae.snowthing.global.security;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Store;

/**
 * 통합 테스트가 속도 제한 창을 저장소와 무관하게 들여다보고 앞당기게 한다(IKA-133). 같은 시나리오를 MySQL과 Redis 저장소에 똑같이 돌리기 위해 쓴다. 키는
 * 접두사로 고른다(예: {@code snowthing:limits:login:pair:}).
 */
public final class BudgetWindowFixture {
    private final Store store;
    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public BudgetWindowFixture(Store store, JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.store = store;
        this.jdbc = jdbc;
        this.redis = redis;
    }

    /** 공유 컨텍스트의 limiter 빈이 쓸 저장소를 바꾼다. 테스트가 끝나면 MYSQL로 되돌린다. */
    public static void use(SharedRequestLimiter limiter, Store store) {
        ReflectionTestUtils.setField(limiter, "store", store);
    }

    private Set<String> redisKeys(String prefix) {
        Set<String> keys = redis.keys(RedisRequestBudgetStore.redisKey(prefix) + "*");
        return keys == null ? Set.of() : keys;
    }

    /** 두 저장소 모두에서 지운다. */
    public void clear(String prefix) {
        jdbc.update("DELETE FROM request_budget_window WHERE budget_key LIKE ?", prefix + "%");
        clearRedis(prefix);
    }

    public void clearRedis(String prefix) {
        var keys = redisKeys(prefix);
        if (!keys.isEmpty()) redis.delete(keys);
    }

    /** 창이 다 지난 것처럼 만든다. Redis는 키를 지운다(TTL이 끝난 키와 같다). */
    public void expire(String prefix) {
        if (store == Store.REDIS) {
            var keys = redisKeys(prefix);
            if (!keys.isEmpty()) redis.delete(keys);
        } else {
            jdbc.update(
                    "UPDATE request_budget_window SET expires_at_millis=1 WHERE budget_key LIKE ?",
                    prefix + "%");
        }
    }

    /** 창의 남은 시간을 바꾼다. */
    public void setRemainingMillis(String prefix, long millis) {
        if (store == Store.REDIS) {
            for (var key : redisKeys(prefix)) redis.expire(key, millis, TimeUnit.MILLISECONDS);
        } else {
            jdbc.update(
                    "UPDATE request_budget_window SET expires_at_millis=FLOOR(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(6))*1000)+? WHERE budget_key LIKE ?",
                    millis,
                    prefix + "%");
        }
    }

    /** 접두사에 맞는 창 하나의 남은 시간. */
    public long remainingMillis(String prefix) {
        if (store == Store.REDIS) {
            var keys = redisKeys(prefix);
            if (keys.size() != 1) throw new IllegalStateException("expected one key: " + keys);
            return redis.getExpire(keys.iterator().next(), TimeUnit.MILLISECONDS);
        }
        return jdbc.queryForObject(
                "SELECT expires_at_millis-FLOOR(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(6))*1000) FROM request_budget_window WHERE budget_key LIKE ?",
                Long.class,
                prefix + "%");
    }

    /** 접두사에 맞는 창의 키(저장소 접두사를 뺀 원래 키). */
    public List<String> keys(String prefix) {
        if (store == Store.REDIS) {
            return redisKeys(prefix).stream()
                    .map(key -> key.substring(RedisRequestBudgetStore.KEY_PREFIX.length()))
                    .toList();
        }
        return jdbc.queryForList(
                "SELECT budget_key FROM request_budget_window WHERE budget_key LIKE ?",
                String.class,
                prefix + "%");
    }
}
