package com.ikae.snowthing.domain.auth.apple;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 제공자 리프레시 토큰(Apple)을 DB에 암호화해 둔다(IKA-150). AES-256-GCM, 값은 {@code base64url(iv 12바이트 + 암호문)}.
 *
 * <p>키는 {@code snowthing.oauth2.apple.token-encryption-key}. 비어 있으면 운영에 이미 있는 이메일 인증 비밀값에서 용도를 붙여
 * 파생한다(OAuthStateCookie와 같은 방식, 새 환경변수 없이 동작).
 */
@Component
public class ProviderTokenCipher {

    private static final String KEY_PURPOSE = "snowthing-provider-token-v1";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom secureRandom = new SecureRandom();

    public ProviderTokenCipher(
            @Value("${snowthing.oauth2.apple.token-encryption-key:}") String configuredKey,
            @Value("${snowthing.email.verification.secret}") String fallbackSecret) {
        byte[] material =
                configuredKey != null && !configuredKey.isBlank()
                        ? configuredKey.getBytes(StandardCharsets.UTF_8)
                        : fallbackSecret.getBytes(StandardCharsets.UTF_8);
        // 어떤 길이의 비밀값이든 용도를 붙인 HMAC으로 32바이트 키를 만든다.
        this.key = new SecretKeySpec(hmac(material, KEY_PURPOSE), "AES");
    }

    public String encrypt(String plain) {
        if (plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(
                            ByteBuffer.allocate(iv.length + encrypted.length)
                                    .put(iv)
                                    .put(encrypted)
                                    .array());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** 복호화한다. 키가 바뀌었거나 값이 깨졌으면 null이다. */
    public String decrypt(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        try {
            byte[] all = Base64.getUrlDecoder().decode(encoded);
            if (all.length <= IV_BYTES) {
                return null;
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES));
            byte[] plain = cipher.doFinal(all, IV_BYTES, all.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            return null;
        }
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
