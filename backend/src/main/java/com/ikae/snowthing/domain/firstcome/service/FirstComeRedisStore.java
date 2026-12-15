package com.ikae.snowthing.domain.firstcome.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.firstcome.service.FirstComeEntryOutcome.Result;

/**
 * 선착순 신청을 레디스 Lua 스크립트 하나로 처리한다 (IKA-231).
 *
 * <p>스크립트는 다른 명령과 섞이지 않고 한 번에 실행된다. 그래서 "이미 당첨인지 확인 → 남은 자리 확인 → 당첨 기록 → 스트림에 추가"가 잠금 없이도 한 덩어리로
 * 일어난다. 200명이 동시에 눌러도 정원을 넘지 않고, 같은 회원이 두 번 당첨되지 않는다. 당첨과 스트림 추가가 같은 스크립트라 당첨은 됐는데 기록할 사건이 없는 경우도
 * 생기지 않는다.
 *
 * <p>당첨 시각은 레디스 서버 시계(TIME)로 적는다. 서버가 여러 대여도 같은 시계로 순서를 본다.
 *
 * <p>연결 실패, 시간 초과는 예외로 그대로 던진다. 선착순은 MySQL로 넘기지 않는다. 두 저장소가 따로 세면 정원을 넘을 수 있기 때문이다.
 */
@Component
public class FirstComeRedisStore {

    // KEYS[1]: 당첨 해시, KEYS[2]: 당첨 스트림.
    // ARGV[1]: 회원 ID, ARGV[2]: 정원, ARGV[3]: 이벤트 ID, ARGV[4]: 해시 만료 시각(epoch ms).
    // 돌려주는 값: {1, 순번} 당첨, {2, 순번} 이미 당첨, {0, 0} 정원 참.
    private static final String ENTER_SCRIPT =
            """
            local rank = redis.call('HGET', KEYS[1], ARGV[1])
            if rank then return {2, tonumber(rank)} end
            local taken = redis.call('HLEN', KEYS[1])
            if taken >= tonumber(ARGV[2]) then return {0, 0} end
            rank = taken + 1
            redis.call('HSET', KEYS[1], ARGV[1], rank)
            if taken == 0 then redis.call('PEXPIREAT', KEYS[1], ARGV[4]) end
            local now = redis.call('TIME')
            local wonAt = tonumber(now[1]) * 1000 + math.floor(tonumber(now[2]) / 1000)
            redis.call('XADD', KEYS[2], '*', 'eventId', ARGV[3], 'memberId', ARGV[1],
                'rank', tostring(rank), 'wonAt', tostring(wonAt))
            return {1, rank}
            """;

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> ENTER = RedisScript.of(ENTER_SCRIPT, List.class);

    private final StringRedisTemplate redis;
    private final String winStream;

    @Autowired
    public FirstComeRedisStore(StringRedisTemplate redis) {
        this(redis, FirstComeKeys.WIN_STREAM);
    }

    /** 테스트용. 앱의 소비자가 읽는 스트림과 섞이지 않게 다른 스트림을 쓴다. */
    FirstComeRedisStore(StringRedisTemplate redis, String winStream) {
        this.redis = redis;
        this.winStream = winStream;
    }

    public FirstComeEntryOutcome enter(
            long eventId, long memberId, int capacity, long expireAtEpochMillis) {
        List<?> result =
                redis.execute(
                        ENTER,
                        List.of(FirstComeKeys.entrants(eventId), winStream),
                        Long.toString(memberId),
                        Integer.toString(capacity),
                        Long.toString(eventId),
                        Long.toString(expireAtEpochMillis));
        if (result == null || result.size() < 2) {
            throw new IllegalStateException("first come script returned no outcome");
        }
        int code = ((Number) result.get(0)).intValue();
        int rank = ((Number) result.get(1)).intValue();
        return switch (code) {
            case 1 -> new FirstComeEntryOutcome(Result.WON, rank);
            case 2 -> new FirstComeEntryOutcome(Result.ALREADY_WON, rank);
            default -> new FirstComeEntryOutcome(Result.SOLD_OUT, 0);
        };
    }

    /** 지금까지 당첨된 수. 해시가 없으면(아직 아무도 신청 안 함, 또는 만료) 0. */
    public long taken(long eventId) {
        Long size = redis.opsForHash().size(FirstComeKeys.entrants(eventId));
        return size == null ? 0 : size;
    }

    /** 회원의 당첨 순번. 당첨이 아니면 null. */
    public Integer rankOf(long eventId, long memberId) {
        Object rank =
                redis.opsForHash().get(FirstComeKeys.entrants(eventId), Long.toString(memberId));
        return rank == null ? null : Integer.valueOf(rank.toString());
    }
}
