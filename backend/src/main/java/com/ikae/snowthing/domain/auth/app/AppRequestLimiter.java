package com.ikae.snowthing.domain.auth.app;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.SharedRequestLimiter;

/**
 * 앱 로그인 API(/api/v1/auth/app/*) 요청 한도(IKA-148). IP 기준 분당 60회, 회원 기준 분당 20회. 창은 서버 여러 대가 함께 쓰는
 * SharedRequestLimiter(MySQL 또는 Redis)에 둔다.
 *
 * <p>코드, 토큰은 256비트라 추측 공격용이 아니라, 웹뷰 로그인과 코드 발급이 호출마다 Redis, DB에 쓰는 것을 묶어 두려는 한도다. 테스트는 같은 IP로 반복하므로
 * {@code snowthing.auth.app.rate-limit-enabled=false}로 끈다.
 */
@Component
public class AppRequestLimiter {

    static final int MAX_PER_IP = 60;
    static final int MAX_PER_MEMBER = 20;
    static final Duration WINDOW = Duration.ofMinutes(1);

    private final SharedRequestLimiter sharedLimiter;
    private final boolean enabled;

    public AppRequestLimiter(
            SharedRequestLimiter sharedLimiter,
            @Value("${snowthing.auth.app.rate-limit-enabled:true}") boolean enabled) {
        this.sharedLimiter = sharedLimiter;
        this.enabled = enabled;
    }

    /**
     * @param clientIp IP 기준 한도를 셀 IP. 이미 센 요청이면 null
     * @param memberPublicId 회원을 알면 회원 기준 한도도 센다. 모르면 null
     */
    public void check(String clientIp, String memberPublicId) {
        if (!enabled) {
            return;
        }
        List<SharedRequestLimiter.Limit> limits = new ArrayList<>();
        if (clientIp != null) {
            limits.add(
                    new SharedRequestLimiter.Limit("app-auth:ip:" + clientIp, MAX_PER_IP, WINDOW));
        }
        if (memberPublicId != null) {
            limits.add(
                    new SharedRequestLimiter.Limit(
                            "app-auth:member:" + memberPublicId, MAX_PER_MEMBER, WINDOW));
        }
        if (limits.isEmpty()) {
            return;
        }
        if (!sharedLimiter.acquire(limits).allowed()) {
            throw new CustomException(ErrorCode.APP_RATE_LIMIT);
        }
    }
}
