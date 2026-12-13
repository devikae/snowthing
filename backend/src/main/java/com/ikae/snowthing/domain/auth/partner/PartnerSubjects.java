package com.ikae.snowthing.domain.auth.partner;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 파트너별 가명 ID. {@code HMAC-SHA256(가명 비밀값, memberId + ":" + clientId)}를 base64url(패딩 없이 43자)로 쓴다. 내부
 * memberId가 밖으로 나가지 않고, 파트너끼리 같은 회원을 이어 볼 수 없다.
 */
final class PartnerSubjects {

    private PartnerSubjects() {}

    static String subject(String pairwiseSecret, long memberId, String clientId) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(hmacSha256(pairwiseSecret, memberId + ":" + clientId));
    }

    static byte[] hmacSha256(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HmacSHA256 unavailable", exception);
        }
    }
}
