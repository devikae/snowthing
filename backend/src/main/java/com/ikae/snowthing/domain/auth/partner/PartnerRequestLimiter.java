package com.ikae.snowthing.domain.auth.partner;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.SharedRequestLimiter;

/**
 * 파트너 인가 API(/api/v1/auth/partner/*) 요청 한도. 창은 서버 여러 대가 함께 쓰는 SharedRequestLimiter에 둔다.
 *
 * <ul>
 *   <li>브라우저 쪽(시작, 동의 화면): IP 기준 분당 30회, 회원 기준 분당 20회.
 *   <li>서버끼리 교환: IP 기준 분당 60회, 클라이언트 기준 분당 300회. 파트너 서버 한 대가 여러 사용자를 대신 부르므로 넉넉히 둔다.
 * </ul>
 *
 * <p>테스트는 같은 IP로 반복하므로 {@code snowthing.auth.partner.rate-limit-enabled=false}로 끈다.
 */
@Component
public class PartnerRequestLimiter {

    static final int BROWSER_PER_IP = 30;
    static final int PER_MEMBER = 20;
    static final int TOKEN_PER_IP = 60;
    static final int TOKEN_PER_CLIENT = 300;
    static final Duration WINDOW = Duration.ofMinutes(1);

    private final SharedRequestLimiter sharedLimiter;
    private final boolean enabled;

    public PartnerRequestLimiter(
            SharedRequestLimiter sharedLimiter,
            @Value("${snowthing.auth.partner.rate-limit-enabled:true}") boolean enabled) {
        this.sharedLimiter = sharedLimiter;
        this.enabled = enabled;
    }

    /** 브라우저에서 오는 요청. 회원을 모르면 memberPublicId는 null. */
    public void checkBrowser(String clientIp, String memberPublicId) {
        List<SharedRequestLimiter.Limit> limits = new ArrayList<>();
        if (clientIp != null) {
            limits.add(limit("partner:ip:" + clientIp, BROWSER_PER_IP));
        }
        if (memberPublicId != null) {
            limits.add(limit("partner:member:" + memberPublicId, PER_MEMBER));
        }
        acquire(limits);
    }

    /** 파트너 서버의 코드 교환. clientId는 확인 전 값일 수 있어 길이를 묶어 키로 쓴다. */
    public void checkToken(String clientIp, String clientId) {
        List<SharedRequestLimiter.Limit> limits = new ArrayList<>();
        if (clientIp != null) {
            limits.add(limit("partner-token:ip:" + clientIp, TOKEN_PER_IP));
        }
        if (clientId != null && !clientId.isBlank() && clientId.length() <= 50) {
            limits.add(limit("partner-token:client:" + clientId, TOKEN_PER_CLIENT));
        }
        acquire(limits);
    }

    private void acquire(List<SharedRequestLimiter.Limit> limits) {
        if (!enabled || limits.isEmpty()) {
            return;
        }
        if (!sharedLimiter.acquire(limits).allowed()) {
            throw new CustomException(ErrorCode.PARTNER_RATE_LIMIT);
        }
    }

    private static SharedRequestLimiter.Limit limit(String key, int count) {
        return new SharedRequestLimiter.Limit(key, count, WINDOW);
    }
}
