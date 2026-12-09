package com.ikae.snowthing.global.security;

/** 글쓰기, 비회원 비밀번호, 비회원 추천 제한 통합 테스트 전부를 Redis 저장소로 다시 돌린다(IKA-133). */
class ContentWriteRateLimitRedisIntegrationTest extends ContentWriteRateLimitIntegrationTest {
    @Override
    protected SharedRequestLimiter.Store store() {
        return SharedRequestLimiter.Store.REDIS;
    }
}
