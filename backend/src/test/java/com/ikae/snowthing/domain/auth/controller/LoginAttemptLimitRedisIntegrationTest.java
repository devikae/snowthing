package com.ikae.snowthing.domain.auth.controller;

import com.ikae.snowthing.global.security.SharedRequestLimiter;

/** 로그인 시도 제한 통합 테스트 전부를 Redis 저장소로 다시 돌린다. MySQL과 같은 결과여야 한다(IKA-133). */
class LoginAttemptLimitRedisIntegrationTest extends LoginAttemptLimitIntegrationTest {
    @Override
    protected SharedRequestLimiter.Store store() {
        return SharedRequestLimiter.Store.REDIS;
    }
}
