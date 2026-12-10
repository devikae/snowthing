package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TokenAuthConfigTest {

    @Test
    @DisplayName("IKA-139 세션이 없어 토큰 플래그를 끄면 기동을 막는다")
    void disabledFlagFailsStartup() {
        assertThatThrownBy(() -> new TokenAuthConfig(properties(false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("IKA-139");
    }

    @Test
    @DisplayName("플래그가 켜져 있으면 그대로 뜬다")
    void enabledFlagStarts() {
        assertThatCode(() -> new TokenAuthConfig(properties(true))).doesNotThrowAnyException();
    }

    private static TokenAuthProperties properties(boolean enabled) {
        return new TokenAuthProperties(
                enabled,
                "",
                "",
                true,
                "snowthing",
                "snowthing-api",
                Duration.ofMinutes(15),
                Duration.ofDays(30),
                Duration.ofMinutes(60),
                Duration.ofHours(8),
                Duration.ofSeconds(60),
                "SNOWTHING_ACCESS",
                "SNOWTHING_REFRESH",
                "/api/v1/auth/refresh");
    }
}
