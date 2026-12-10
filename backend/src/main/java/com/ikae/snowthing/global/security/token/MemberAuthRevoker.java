package com.ikae.snowthing.global.security.token;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 회원의 리프레시 토큰을 모두 지운다(IKA-136, 설계 02_token.md 4장). 세션 강제 로그아웃({@code
 * MemberSessionRegistry.invalidateAll})이 함께 부른다. 세션을 지우는 T7 전까지는 세션 무효화와 이 삭제가 짝으로 돈다.
 *
 * <p>이미 나간 액세스 토큰은 최대 15분 남는다. 정지, 탈퇴, 권한 변경은 요청마다 회원 행을 읽으므로 바로 막힌다. 남는 것은 "비밀번호를 바꾼 뒤 다른 기기의 액세스가
 * 최대 15분 더 쓰인다" 하나이고 설계에서 받아들였다.
 *
 * <p>채팅 연결은 아직 세션 id로 묶여 있어 세션 무효화가 끊는다. 토큰으로 붙는 채팅(T6)부터 여기서 회원 기준으로 끊는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MemberAuthRevoker {

    private final RefreshTokenStore refreshTokenStore;
    private final TokenAuthProperties properties;

    /** 정지, 탈퇴, 권한 변경, 재사용 감지. Redis가 실패해도 진행한다. 남은 family는 재발급 때 회원 상태로 거절되고 TTL로 사라진다. */
    public void revokeAll(String memberPublicId) {
        try {
            refreshTokenStore.deleteAllForMember(memberPublicId);
        } catch (RuntimeException exception) {
            if (properties.enabled()) {
                log.warn(
                        "리프레시 토큰 일괄 삭제 실패 member={} error={}",
                        memberPublicId,
                        exception.getClass().getSimpleName());
            }
        }
    }

    /**
     * 비밀번호 변경과 재설정. 다른 기기를 끊는 것이 목적이라 Redis 삭제가 실패하면 503을 던져 비밀번호 변경 트랜잭션도 되돌린다. 플래그가 꺼져 있으면 토큰이
     * 쓰이지 않으므로 실패해도 막지 않는다.
     */
    public void revokeAllOrThrow(String memberPublicId) {
        try {
            refreshTokenStore.deleteAllForMember(memberPublicId);
        } catch (RuntimeException exception) {
            if (!properties.enabled()) {
                return;
            }
            log.warn(
                    "리프레시 토큰 일괄 삭제 실패, 비밀번호 변경 중단 member={} error={}",
                    memberPublicId,
                    exception.getClass().getSimpleName());
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
    }
}
