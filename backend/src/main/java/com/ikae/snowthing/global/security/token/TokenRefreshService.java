package com.ikae.snowthing.global.security.token;

import java.time.Duration;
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
        Refreshed refreshed;
        try {
            refreshed = rotate(cookieValue);
        } catch (CustomException exception) {
            if (exception.getErrorCode() == ErrorCode.LOGIN_REQUIRED) {
                tokenCookieIssuer.clearCookies(response);
            }
            throw exception;
        }
        tokenCookieIssuer.writeAccessCookie(
                response, refreshed.accessToken(), refreshed.remaining());
        if (refreshed.refreshToken() != null) {
            tokenCookieIssuer.writeRefreshCookie(
                    response, refreshed.refreshToken(), refreshed.remaining());
        }
    }

    /**
     * 리프레시 값({@code {familyId}.{secret}})으로 재발급한다. 쿠키를 쓰지 않는 앱(IKA-148)과 웹이 함께 쓴다.
     *
     * @throws CustomException 다시 로그인해야 하면 {@code LOGIN_REQUIRED}, 저장소 오류면 {@code
     *     TOKEN_STORE_UNAVAILABLE}
     */
    public Refreshed rotate(String refreshValue) {
        return rotate(refreshValue, false);
    }

    /**
     * @param reissueOnGrace 앱이면 true. 유예 안의 재시도에도 새 리프레시를 준다({@link
     *     RefreshTokenStore#rotate(String, boolean)})
     */
    public Refreshed rotate(String refreshValue, boolean reissueOnGrace) {
        RefreshTokenStore.RotationResult result;
        try {
            result = refreshTokenStore.rotate(refreshValue, reissueOnGrace);
        } catch (RuntimeException exception) {
            log.warn("리프레시 재발급 저장소 오류: {}", exception.getClass().getSimpleName());
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        return switch (result.outcome()) {
            case INVALID -> throw new CustomException(ErrorCode.LOGIN_REQUIRED);
            case REUSED -> {
                log.warn("리프레시 토큰 재사용 감지, 회원의 모든 로그인 해제 member={}", result.publicId());
                memberSessionRegistry.invalidateAll(result.publicId());
                throw new CustomException(ErrorCode.LOGIN_REQUIRED);
            }
            case ROTATED, GRACE -> issue(result);
        };
    }

    private Refreshed issue(RefreshTokenStore.RotationResult result) {
        Optional<Member> member = memberRepository.findByPublicId(result.publicId());
        if (member.isEmpty() || !isActive(member.get())) {
            try {
                refreshTokenStore.deleteFamily(result.familyId());
            } catch (RuntimeException exception) {
                log.warn("비활성 회원 family 삭제 실패: {}", exception.getClass().getSimpleName());
            }
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        String accessToken =
                accessTokenService.issue(
                        result.publicId(),
                        member.get().getId(),
                        result.familyId(),
                        result.authTime());
        return new Refreshed(accessToken, result.newCookieValue(), result.remaining());
    }

    private static boolean isActive(Member member) {
        CustomUserDetails userDetails = new CustomUserDetails(member);
        return userDetails.isEnabled() && userDetails.isAccountNonLocked();
    }

    /**
     * @param refreshToken 회전한 새 리프레시 값. grace(다른 요청이 먼저 회전함)면 null이다
     * @param remaining family의 남은 수명
     */
    public record Refreshed(String accessToken, String refreshToken, Duration remaining) {}
}
