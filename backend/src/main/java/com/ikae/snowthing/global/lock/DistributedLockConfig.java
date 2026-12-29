package com.ikae.snowthing.global.lock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.ikae.snowthing.global.cache.GlobalCache;

import lombok.extern.slf4j.Slf4j;

/**
 * 서버 간 잠금 빈 (IKA-231, ADR-4604). 글로벌 캐시와 같은 설정 {@code snowthing.cache.store}로 고른다.
 *
 * <p>redis일 때만 레디스 잠금을 쓴다. local이면 서버마다 캐시가 따로라 다른 서버가 받은 값을 볼 수 없다. 이때 잠금 때문에 수집을 건너뛰면 그 서버는 값이 없는
 * 채로 남는다. 그래서 local은 잠금 없이(서버 안 조정만) 둔다.
 */
@Slf4j
@Configuration
public class DistributedLockConfig {

    @Bean
    public DistributedLock distributedLock(
            StringRedisTemplate redis, @Value("${snowthing.cache.store:local}") String store) {
        GlobalCache.Store parsed = GlobalCache.Store.parse(store);
        log.info("distributed lock: {}", parsed == GlobalCache.Store.REDIS ? "redis" : "none");
        return parsed == GlobalCache.Store.REDIS
                ? new RedisDistributedLock(redis)
                : DistributedLock.NONE;
    }
}
