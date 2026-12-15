package com.ikae.snowthing.point.ranking;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 주간 랭킹 빈 (IKA-232). 레디스 템플릿은 만들어 두지만 연결은 처음 명령을 보낼 때 맺는다. 플래그가 꺼져 있으면 그 명령이 없다. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(RankingProperties.class)
public class RankingConfig {

    @Bean
    public WeeklyRankingRedisStore weeklyRankingRedisStore(
            StringRedisTemplate redis, RankingProperties properties) {
        return new WeeklyRankingRedisStore(redis, properties.keyPrefix(), properties.keyTtl());
    }

    @Bean
    public WeeklyRankingService weeklyRankingService(
            RankingProperties properties,
            WeeklyRankingRedisStore store,
            WeeklyRankingRepository repository) {
        return new WeeklyRankingService(properties, store, repository, Clock.systemUTC());
    }
}
