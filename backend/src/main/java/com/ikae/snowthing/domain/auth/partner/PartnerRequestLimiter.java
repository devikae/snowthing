package com.ikae.snowthing.domain.auth.partner;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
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
    static final int WRITE_PER_CLIENT = 120;
    static final int WRITE_PER_SUBJECT = 6;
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

    /** 파트너 서버의 코드 교환. 인증 전이라 IP만 센다. */
    public void checkTokenIp(String clientIp) {
        if (clientIp != null) {
            acquire(List.of(limit("partner-token:ip:" + clientIp, TOKEN_PER_IP)));
        }
    }

    /** 비밀값을 확인한 클라이언트의 교환 한도. */
    public void checkClient(String clientId) {
        acquire(List.of(limit("partner-token:client:" + clientId, TOKEN_PER_CLIENT)));
    }

    /**
     * 파트너가 회원 대신 쓰는 요청(IKA-234). 비밀값을 확인한 뒤에 부른다. 회원 한 명이 분당 6회, 파트너 전체가 분당 120회다. 회원별 하루 한도와 웹과 같은
     * 쓰기 한도는 각 기능 서비스가 따로 센다.
     */
    public void checkWrite(String clientId, String subject) {
        acquire(
                List.of(
                        limit("partner-write:client:" + clientId, WRITE_PER_CLIENT),
                        limit(subjectBudgetKey(clientId, subject), WRITE_PER_SUBJECT)));
    }

    /** budget_key는 VARCHAR(100)이다. 클라이언트 ID(50자)와 가명 ID(64자)를 그대로 붙이면 넘칠 수 있어 해시한다. */
    static String subjectBudgetKey(String clientId, String subject) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest((clientId + ":" + subject).getBytes(StandardCharsets.UTF_8));
            return "partner-write:subject:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private void acquire(List<SharedRequestLimiter.Limit> limits) {
        if (!enabled || limits.isEmpty()) {
            return;
        }
        SharedRequestLimiter.Decision decision = sharedLimiter.acquire(limits);
        if (!decision.available()) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        if (!decision.allowed()) {
            throw new CustomException(ErrorCode.PARTNER_RATE_LIMIT);
        }
    }

    private static SharedRequestLimiter.Limit limit(String key, int count) {
        return new SharedRequestLimiter.Limit(key, count, WINDOW);
    }
}
