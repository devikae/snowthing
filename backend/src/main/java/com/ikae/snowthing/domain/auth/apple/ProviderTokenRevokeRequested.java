package com.ikae.snowthing.domain.auth.apple;

import java.util.List;

/**
 * 탈퇴나 연결 해제로 지운 소셜 계정의 제공자 토큰을 철회해 달라는 이벤트(IKA-150). 커밋된 뒤에만 철회한다.
 *
 * @param encryptedRefreshTokens ProviderTokenCipher로 암호화된 Apple 리프레시 토큰
 */
public record ProviderTokenRevokeRequested(List<String> encryptedRefreshTokens) {}
