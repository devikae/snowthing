package com.ikae.snowthing.domain.auth.partner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.SharedRequestLimiter;

class PartnerAuthUnitTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    private static PartnerAuthProperties properties(String pairwise, String clientSecret) {
        return new PartnerAuthProperties(
                pairwise,
                Map.of(
                        "powders",
                        new PartnerAuthProperties.Client(
                                "powders",
                                clientSecret,
                                List.of("powders://link/callback"),
                                null,
                                null)),
                Duration.ofMinutes(15),
                Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("가명 비밀값이나 클라이언트 비밀값이 비어 있으면 파트너가 꺼진다")
    void clientDisabledWithoutSecrets() {
        assertThat(properties(SECRET, SECRET).client("powders")).isPresent();
        assertThat(properties("", SECRET).client("powders")).isEmpty();
        assertThat(properties(SECRET, "").client("powders")).isEmpty();
        assertThat(properties(SECRET, SECRET).client("unknown")).isEmpty();
    }

    @Test
    @DisplayName("32바이트보다 짧은 비밀값은 시작할 때 거절한다")
    void shortSecretsFailFast() {
        assertThatThrownBy(() -> properties("short", SECRET))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> properties(SECRET, "short"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(
                        () ->
                                new PartnerAuthProperties(
                                        SECRET,
                                        Map.of(
                                                "powders",
                                                new PartnerAuthProperties.Client(
                                                        "powders",
                                                        SECRET,
                                                        List.of("powders://link/callback"),
                                                        "https://partner.example/hook",
                                                        "")),
                                        null,
                                        null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("가명 ID는 회원과 클라이언트마다 다르고 같은 입력이면 같다")
    void subjectIsPairwise() {
        String a = PartnerSubjects.subject(SECRET, 1L, "powders");
        assertThat(a).isEqualTo(PartnerSubjects.subject(SECRET, 1L, "powders")).hasSize(43);
        assertThat(a).isNotEqualTo(PartnerSubjects.subject(SECRET, 2L, "powders"));
        assertThat(a).isNotEqualTo(PartnerSubjects.subject(SECRET, 1L, "other"));
        assertThat(a).isNotEqualTo(PartnerSubjects.subject(SECRET + "x", 1L, "powders"));
    }

    @Test
    @DisplayName("요청 한도를 넘으면 429 코드로 막고, 꺼져 있으면 창을 세지 않는다")
    void rateLimit() {
        SharedRequestLimiter shared = mock(SharedRequestLimiter.class);
        given(shared.acquire(anyList())).willReturn(new SharedRequestLimiter.Decision(true, 30));
        PartnerRequestLimiter limiter = new PartnerRequestLimiter(shared, true);
        assertThatThrownBy(() -> limiter.checkClient("powders"))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PARTNER_RATE_LIMIT);
        assertThatThrownBy(() -> limiter.checkBrowser("127.0.0.1", "member"))
                .isInstanceOf(CustomException.class);

        SharedRequestLimiter unused = mock(SharedRequestLimiter.class);
        new PartnerRequestLimiter(unused, false).checkTokenIp("127.0.0.1");
        new PartnerRequestLimiter(unused, false).checkClient("powders");
        verifyNoInteractions(unused);

        // 한도 저장소에 닿지 못하면 한도 초과가 아니라 일시 장애로 알린다.
        SharedRequestLimiter down = mock(SharedRequestLimiter.class);
        given(down.acquire(anyList())).willReturn(new SharedRequestLimiter.Decision(false, 0));
        assertThatThrownBy(() -> new PartnerRequestLimiter(down, true).checkTokenIp("127.0.0.1"))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_STORE_UNAVAILABLE);
    }

    @Test
    @DisplayName("알림 서명은 sha256= 뒤에 timestamp.본문의 HMAC-SHA256 소문자 hex다")
    void webhookSignatureFormat() {
        String signature = PartnerWebhookSignature.sign(SECRET, 1700000000L, "{\"a\":1}");
        assertThat(signature).startsWith("sha256=").hasSize(7 + 64);
        assertThat(signature.substring(7)).matches("[0-9a-f]{64}");
        assertThat(signature)
                .isNotEqualTo(PartnerWebhookSignature.sign(SECRET, 1700000001L, "{\"a\":1}"));
    }
}
