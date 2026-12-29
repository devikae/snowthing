package com.ikae.snowthing.global.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Decision;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;

import io.lettuce.core.ExpireArgs;
import io.lettuce.core.LettuceFutures;
import io.lettuce.core.RedisFuture;
import io.lettuce.core.api.async.RedisAsyncCommands;
import lombok.extern.slf4j.Slf4j;

/**
 * 처리량 제한 창을 Redis 키 하나로 둔다(IKA-133). 값은 쓴 횟수, 키의 만료(PTTL)가 창의 끝이다. 만료는 Redis 서버 시계로 잰다.
 *
 * <p>먼저 INCR로 올리고, 돌려받은 값이 상한을 넘으면 거절한다. INCR은 명령 하나라 원자적이고 올린 뒤의 값을 돌려주므로, 동시에 온 요청은 서로 다른 번호를
 * 받는다. 상한 이하의 번호를 받은 요청만 통과하니 Lua나 잠금 없이도 상한을 넘지 못한다.
 *
 * <p>상한이 여러 개면 모두 올려 보고, 하나라도 넘었으면 올린 만큼 DECR로 되돌린다. 올리고 되돌리는 짧은 사이에는 값이 실제보다 커서, 상한 직전의 다른 요청이 거절될
 * 수 있다.
 *
 * <p>연결 실패, 시간 초과, 메모리 부족(noeviction)은 예외로 그대로 던진다. MySQL 전환은 {@link SharedRequestLimiter}가 한다.
 */
@Slf4j
@Component
public class RedisRequestBudgetStore implements RequestBudgetStore {
    /** Redis 안에서 처리량 제한 키를 다른 용도(리프레시 토큰 등)와 나눈다. */
    static final String KEY_PREFIX = "rate-limit:";

    /**
     * 남은 시간이 이보다 짧은 창은 되돌리지 않는다. 되돌리는 DECR이 도착하기 전에 창이 끝나면 새로 열린 창의 횟수를 깎아 상한을 하나 넘길 수 있다. 곧 사라질
     * 창이라 그대로 둬도 된다. 명령 시간 제한(200ms)보다 길게 잡았다.
     */
    static final Duration ROLLBACK_MARGIN = Duration.ofMillis(500);

    /** 되돌릴 창이 이미 사라져 0으로 다시 만들어진 키를 이만큼 뒤에 지운다. */
    private static final long EMPTY_KEY_MILLIS = 1_000;

    private static final int COMMANDS_PER_LIMIT = 3;
    private static final ExpireArgs IF_NO_EXPIRY = ExpireArgs.Builder.nx();

    private final StringRedisTemplate redis;

    public RedisRequestBudgetStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    static String redisKey(String key) {
        return KEY_PREFIX + key;
    }

    private static byte[] rawKey(String key) {
        return redisKey(key).getBytes(StandardCharsets.UTF_8);
    }

    private static long windowMillis(Limit limit) {
        return Math.max(1, limit.duration().toMillis());
    }

    @Override
    public Decision acquire(List<Limit> limits) {
        // 상한마다 세 명령을 한 번에 보낸다. PEXPIRE NX는 만료가 없는 키에만 만료를 건다. 새 창이면 INCR이 만든 키에 걸리고, INCR 직후 연결이 끊겨
        // 만료 없이 남은 키도 다음 요청이 고친다.
        List<Object> replies =
                pipeline(
                        (commands, sent) -> {
                            for (var limit : limits) {
                                byte[] key = rawKey(limit.key());
                                sent.add(commands.incr(key));
                                sent.add(commands.pexpire(key, windowMillis(limit), IF_NO_EXPIRY));
                                sent.add(commands.pttl(key));
                            }
                        });
        if (replies.size() != limits.size() * COMMANDS_PER_LIMIT) {
            throw new IllegalStateException("rate limit pipeline returned " + replies.size());
        }

        long retry = 0;
        String deniedKey = null;
        var rollback = new ArrayList<String>(limits.size());
        for (int i = 0; i < limits.size(); i++) {
            var limit = limits.get(i);
            long used = number(replies.get(i * COMMANDS_PER_LIMIT));
            long ttl = number(replies.get(i * COMMANDS_PER_LIMIT + 2));
            if (ttl > ROLLBACK_MARGIN.toMillis()) rollback.add(limit.key());
            if (used > limit.count()) {
                // 거절 키는 MySQL 구현처럼 키 순서로 처음 찬 것, 다만 :global: 키가 있으면 그것을 고른다.
                if (deniedKey == null || limit.key().contains(":global:")) deniedKey = limit.key();
                retry = Math.max(retry, Math.max(1, (ttl + 999) / 1000));
            }
        }

        if (deniedKey == null) {
            extendSliding(limits);
            return new Decision(true, 0);
        }
        try {
            giveBack(rollback);
        } catch (RuntimeException exception) {
            // 이미 거절로 정해졌다. 예외를 던지면 MySQL이 다시 판단해 통과시킬 수 있다. 못 되돌린 횟수는 창이 끝나면 사라진다.
            log.debug("rate limit rollback failed: {}", exception.getClass().getSimpleName());
        }
        return new Decision(true, retry, deniedKey);
    }

    /** 허용이 정해진 뒤에만 만료를 미룬다. INCR과 함께 보내면 거절된 요청도 창을 늘려 잠금이 끝없이 길어진다. */
    private void extendSliding(List<Limit> limits) {
        var sliding = limits.stream().filter(Limit::sliding).toList();
        if (sliding.isEmpty()) return;
        pipeline(
                (commands, sent) -> {
                    for (var limit : sliding) {
                        sent.add(commands.pexpire(rawKey(limit.key()), windowMillis(limit)));
                    }
                });
    }

    @Override
    public void reset(String key) {
        redis.delete(redisKey(key));
    }

    @Override
    public void refund(String key) {
        giveBack(List.of(key));
    }

    /**
     * 횟수 하나를 되돌린다. acquire처럼 먼저 DECR하고 돌려받은 값을 본다. 0보다 작으면 없는 키나 0인 키를 깎은 것이라 다시 올린다. DECR은 만료를 바꾸지
     * 않아 창의 끝은 그대로다.
     */
    private void giveBack(List<String> keys) {
        if (keys.isEmpty()) return;
        List<Object> replies =
                pipeline(
                        (commands, sent) -> {
                            for (var key : keys) sent.add(commands.decr(rawKey(key)));
                        });
        var belowZero = new ArrayList<String>();
        for (int i = 0; i < keys.size(); i++) {
            if (number(replies.get(i)) < 0) belowZero.add(keys.get(i));
        }
        if (belowZero.isEmpty()) return;
        pipeline(
                (commands, sent) -> {
                    for (var key : belowZero) {
                        sent.add(commands.incr(rawKey(key)));
                        // 없던 키면 DECR이 만료 없이 만들었다. 그대로 두면 지워지지 않는다.
                        sent.add(commands.pexpire(rawKey(key), EMPTY_KEY_MILLIS, IF_NO_EXPIRY));
                    }
                });
    }

    private interface Commands {
        void send(RedisAsyncCommands<byte[], byte[]> commands, List<RedisFuture<?>> replies);
    }

    /**
     * 명령을 기다리지 않고 이어 보낸 뒤 보낸 순서대로 답을 받는다. 하나라도 실패하거나 시간 제한을 넘으면 예외다.
     *
     * <p>{@code executePipelined}는 부를 때마다 전용 연결을 새로 맺어 Lua보다 몇 배 느렸다. 그래서 이미 맺은 공유 연결의 비동기 명령을 바로
     * 쓴다.
     */
    private List<Object> pipeline(Commands commands) {
        return redis.execute(
                (RedisCallback<List<Object>>)
                        connection -> {
                            @SuppressWarnings("unchecked")
                            var async =
                                    (RedisAsyncCommands<byte[], byte[]>)
                                            connection.getNativeConnection();
                            var futures = new ArrayList<RedisFuture<?>>();
                            commands.send(async, futures);
                            long timeout = async.getStatefulConnection().getTimeout().toNanos();
                            long deadline = System.nanoTime() + timeout;
                            var replies = new ArrayList<Object>(futures.size());
                            for (var future : futures) {
                                long left = Math.max(1, deadline - System.nanoTime());
                                replies.add(
                                        LettuceFutures.awaitOrCancel(
                                                future, left, TimeUnit.NANOSECONDS));
                            }
                            return replies;
                        });
    }

    private static long number(Object reply) {
        return ((Number) reply).longValue();
    }
}
