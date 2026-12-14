package com.ikae.snowthing.domain.auth.apple;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 탈퇴, 연결 해제가 커밋된 뒤 Apple 토큰을 철회한다(IKA-150, App Store 심사 5.1.1(v)). 탈퇴 응답을 늦추지 않게 비동기로 돈다.
 *
 * <p>철회가 실패해도 탈퇴는 되돌리지 않는다. 회원 정보는 이미 지워졌고, 사용자는 iPhone 설정의 "Apple로 로그인"에서 직접 연결을 끊을 수 있다. 실패는
 * WARN으로 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AppleTokenRevoker {

    private final AppleClient appleClient;
    private final ProviderTokenCipher cipher;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRevokeRequested(ProviderTokenRevokeRequested event) {
        for (String encrypted : event.encryptedRefreshTokens()) {
            String token = cipher.decrypt(encrypted);
            if (token == null) {
                log.warn("Apple 토큰 복호화 실패, 철회하지 못함");
                continue;
            }
            if (!appleClient.revoke(token)) {
                log.warn("Apple 토큰 철회 실패");
            }
        }
    }
}
