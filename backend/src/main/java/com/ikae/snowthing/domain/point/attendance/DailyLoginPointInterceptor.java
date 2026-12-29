package com.ikae.snowthing.domain.point.attendance;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 로그인한 회원의 API 요청을 출석으로 센다 (IKA-232). 보안 필터가 인증을 마친 뒤, 컨트롤러 직전에 돈다.
 *
 * <p>사람 회원의 로그인만 센다. 주체 클래스가 정확히 CustomUserDetails일 때다. 관리자 API 토큰(ApiTokenUserDetails)과 봇 위임
 * 토큰(BotDelegatedUserDetails)은 하위 클래스라 빠진다. 정지되었거나 탈퇴한 회원(isEnabled false)도 빠진다.
 *
 * <p>무엇이 와도 요청은 그대로 통과시킨다.
 */
@Slf4j
@RequiredArgsConstructor
public class DailyLoginPointInterceptor implements HandlerInterceptor {

    private final DailyLoginPointRecorder recorder;

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!recorder.isEnabled()) {
            return true;
        }
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null
                    && authentication.isAuthenticated()
                    && authentication.getPrincipal() instanceof CustomUserDetails user
                    && user.getClass() == CustomUserDetails.class
                    && user.isEnabled()
                    && user.getMemberId() != null) {
                recorder.onAuthenticatedRequest(user.getMemberId());
            }
        } catch (RuntimeException unexpected) {
            log.debug("daily login point check skipped", unexpected);
        }
        return true;
    }
}
