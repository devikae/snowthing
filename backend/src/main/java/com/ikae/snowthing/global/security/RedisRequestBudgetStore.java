package com.ikae.snowthing.global.security;

import java.util.ArrayList;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Decision;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;

/**
 * 속도 제한 창을 Redis 키 하나로 둔다(IKA-133). 값은 쓴 횟수, 키의 만료(PTTL)가 창의 끝이다.
 *
 * <p>만료는 Redis 서버 시계로 잰다. 앱 서버가 여러 대여도 같은 시계를 보고, 다 쓴 창은 Redis가 지우므로 MySQL처럼 정리 작업이 필요 없다. 여러 상한을
 * 확인하고 쓰는 일은 Lua 스크립트 하나로 한다. Redis는 스크립트를 다른 명령과 섞지 않고 한 번에 실행하므로 행 잠금 없이도 동시 요청이 상한을 넘지 못한다.
 *
 * <p>연결 실패, 시간 초과, 메모리 부족(noeviction)은 예외로 그대로 던진다. MySQL 전환은 {@link SharedRequestLimiter}가 한다.
 */
@Component
public class RedisRequestBudgetStore implements RequestBudgetStore {
    /** Redis 안에서 속도 제한 키를 다른 용도(리프레시 토큰 등)와 나눈다. */
    static final String KEY_PREFIX = "rate-limit:";

    // KEYS[i]: 창 키. ARGV[3i-2..3i]: 상한, 창 길이(ms), sliding(1/0).
    // 1단계에서 하나라도 차 있으면 아무것도 쓰지 않고 {0, 다시 시도까지 초, 거절한 키 번호}를 돌려준다.
    // 거절 키는 MySQL 구현처럼 키 순서로 처음 찬 것, 다만 :global: 키가 있으면 그것을 고른다.
    // PTTL이 0 이하(-2 없음, -1 만료 없음)면 만료된 창으로 보고 1부터 다시 센다.
    private static final String ACQUIRE_SCRIPT =
            """
            local retry, denied = 0, 0
            for i, key in ipairs(KEYS) do
              local ttl = redis.call('PTTL', key)
              if ttl > 0 then
                local used = tonumber(redis.call('GET', key) or '0')
                if used >= tonumber(ARGV[i * 3 - 2]) then
                  local seconds = math.max(1, math.floor((ttl + 999) / 1000))
                  if seconds > retry then retry = seconds end
                  if denied == 0 or string.find(key, ':global:', 1, true) then denied = i end
                end
              end
            end
            if retry > 0 then return {0, retry, denied} end
            for i, key in ipairs(KEYS) do
              local millis = ARGV[i * 3 - 1]
              if redis.call('PTTL', key) <= 0 then
                redis.call('SET', key, 1, 'PX', millis)
              else
                redis.call('INCR', key)
                if ARGV[i * 3] == '1' then redis.call('PEXPIRE', key, millis) end
              end
            end
            return {1, 0, 0}
            """;

    // DECR는 만료를 바꾸지 않는다. 없는 키나 0인 키는 그대로 둔다.
    private static final String REFUND_SCRIPT =
            """
            local used = tonumber(redis.call('GET', KEYS[1]) or '0')
            if used > 0 then redis.call('DECR', KEYS[1]) end
            return 0
            """;

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> ACQUIRE = RedisScript.of(ACQUIRE_SCRIPT, List.class);

    private static final RedisScript<Long> REFUND = RedisScript.of(REFUND_SCRIPT, Long.class);

    private final StringRedisTemplate redis;

    public RedisRequestBudgetStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    static String redisKey(String key) {
        return KEY_PREFIX + key;
    }

    @Override
    public Decision acquire(List<Limit> limits) {
        var keys = new ArrayList<String>(limits.size());
        var args = new ArrayList<String>(limits.size() * 3);
        for (var limit : limits) {
            keys.add(redisKey(limit.key()));
            args.add(Integer.toString(limit.count()));
            args.add(Long.toString(Math.max(1, limit.duration().toMillis())));
            args.add(limit.sliding() ? "1" : "0");
        }
        List<?> result = redis.execute(ACQUIRE, keys, args.toArray());
        if (result == null || result.size() < 3) {
            throw new IllegalStateException("rate limit script returned no decision");
        }
        if (((Number) result.get(0)).longValue() == 1) {
            return new Decision(true, 0);
        }
        long retry = ((Number) result.get(1)).longValue();
        int denied = ((Number) result.get(2)).intValue();
        return new Decision(true, retry, limits.get(denied - 1).key());
    }

    @Override
    public void reset(String key) {
        redis.delete(redisKey(key));
    }

    @Override
    public void refund(String key) {
        redis.execute(REFUND, List.of(redisKey(key)));
    }
}
