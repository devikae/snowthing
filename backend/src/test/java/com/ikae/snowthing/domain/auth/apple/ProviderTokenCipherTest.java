package com.ikae.snowthing.domain.auth.apple;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProviderTokenCipherTest {

    private final ProviderTokenCipher cipher = new ProviderTokenCipher("", "fallback-secret-value");

    @Test
    @DisplayName("암호화한 값은 원문을 담지 않고 같은 키로만 풀린다")
    void roundTrip() {
        String encrypted = cipher.encrypt("org.snowthing.web apple-refresh-token");

        assertThat(encrypted).doesNotContain("apple-refresh-token");
        assertThat(cipher.encrypt("org.snowthing.web apple-refresh-token")).isNotEqualTo(encrypted);
        assertThat(cipher.decrypt(encrypted)).isEqualTo("org.snowthing.web apple-refresh-token");
        assertThat(new ProviderTokenCipher("other-key", "x").decrypt(encrypted)).isNull();
    }

    @Test
    @DisplayName("깨진 값과 null은 null로 돌려준다")
    void broken_ReturnsNull() {
        assertThat(cipher.encrypt(null)).isNull();
        assertThat(cipher.decrypt(null)).isNull();
        assertThat(cipher.decrypt("not-base64!!")).isNull();
        assertThat(cipher.decrypt("AAAA")).isNull();
    }
}
