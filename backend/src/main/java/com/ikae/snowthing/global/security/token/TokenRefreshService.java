package com.ikae.snowthing.global.security.token;

import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Service;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.MemberSessionRegistry;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * {@code POST /api/v1/auth/refresh}(IKA-136, 설계 02_token.md 7장). 리프레시 쿠키로 새 액세스 토큰을 내리고 리프레시를 회전한다.
 *
 * <ul>
 *   <li>리프레시 쿠키가 없거나, family가 없거나, 회원이 정지, 탈퇴, 비활성이면 두 쿠키를 지우고 401.
 *   <li>재사용(탈취 의심)이면 스크립트가 그 회원의 family를 모두 지웠다. 세션과 로그인 유지 토큰도 끊고 401.
 *   <li>Redis에 닿지 못하면 503. 액세스가 남아 있으면 그것으로 버티고, 만료되면 다시 로그인한다. DB로 대신 처리하지 않는다(11장).
 * </ul>
 *
 * <p>auth_time은 family에 저장한 처음 로그인 시각을 이어받는다. 재발급은 "최근 로그인"을 만들지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenRefreshService {

    private final RefreshTokenStore refreshTokenStore;
    private final AccessTokenService accessTokenService;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final MemberRepository memberRepository;
    private final MemberSessionRegistry memberSessionRegistry;

    public void refresh(HttpServletRequest request, HttpServletResponse response) {
        String cookieValue = tokenCookieIssuer.readRefreshCookie(request);
        if (cookieValue == null) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        RefreshTokenStore.RotationResult result;
        try {
            result = refreshTokenStore.rotate(cookieValue);
        } catch (RuntimeException exception) {
            log.warn("리프레시 재발급 저장소 오류: {}", exception.getClass().getSimpleName());
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        switch (result.outcome()) {
            case INVALID -> reject(response);
            case REUSED -> {
                log.warn("리프레시 토큰 재사용 감지, 회원의 모든 로그인 해제 member={}", result.publicId());
                memberSessionRegistry.invalidateAll(result.publicId());
                reject(response);
            }
            case ROTATED, GRACE -> issue(response, result);
        }
    }

    private void issue(HttpServletResponse response, RefreshTokenStore.RotationResult result) {
        Optional<Member> member = memberRepository.findByPublicId(result.publicId());
        if (member.isEmpty() || !isActive(member.get())) {
            try {
                refreshTokenStore.deleteFamily(result.familyId());
            } catch (RuntimeException exception) {
                log.warn("비활성 회원 family 삭제 실패: {}", exception.getClass().getSimpleName());
            }
            reject(response);
            return;
        }
        String accessToken =
                accessTokenService.issue(
                        result.publicId(),
                        member.get().getId(),
                        result.familyId(),
                        result.authTime());
        tokenCookieIssuer.writeAccessCookie(response, accessToken, result.remaining());
        if (result.newCookieValue() != null) {
            tokenCookieIssuer.writeRefreshCookie(
                    response, result.newCookieValue(), result.remaining());
        }
    }

    private static boolean isActive(Member member) {
        CustomUserDetails userDetails = new CustomUserDetails(member);
        return userDetails.isEnabled() && userDetails.isAccountNonLocked();
    }

    private void reject(HttpServletResponse response) {
        tokenCookieIssuer.clearCookies(response);
        throw new CustomException(ErrorCode.LOGIN_REQUIRED);
    }
}
