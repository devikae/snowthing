package com.ikae.snowthing.domain.point.lookup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** 포인트 조회 토큰 발급 (IKA-132). 검증은 point-service의 ServiceTokenVerifier가 한다. */
class PointServiceTokenIssuerTest {

    // point-service ServiceTokenVerifierTest.Contract와 같은 값이다. 한쪽 형식만 바뀌면 두 테스트 중 하나가 깨진다.
    static final String CONTRACT_SECRET = "ika-132-contract-secret-0123456789abcdef";
    static final String CONTRACT_TOKEN =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
                    + ".eyJpc3MiOiJzbm93dGhpbmctYmFja2VuZCIsImF1ZCI6InNub3d0aGluZy1wb2ludCIsInN1YiI6IjEzMiIsImlhdCI6MTc5NjM0MjQwMCwiZXhwIjoxNzk2MzQyNDYwLCJqdGkiOiIwMDAwMDAwMC0wMDAwLTQwMDAtODAwMC0wMDAwMDAwMDAxMzIiLCJzY29wZXMiOlsicG9pbnRzOnJlYWQiXX0"
                    + ".oVG2qnFKKXtLbuzXhAv5C9ApTT4owuSEGBQulVITwUk";
    // point-service ServiceTokenVerifierTest.Rankings와 같은 값이다(IKA-232).
    static final String RANKINGS_CONTRACT_TOKEN =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
                    + ".eyJpc3MiOiJzbm93dGhpbmctYmFja2VuZCIsImF1ZCI6InNub3d0aGluZy1wb2ludCIsInN1YiI6InJhbmtpbmdzIiwiaWF0IjoxNzk2MzQyNDAwLCJleHAiOjE3OTYzNDI0NjAsImp0aSI6IjAwMDAwMDAwLTAwMDAtNDAwMC04MDAwLTAwMDAwMDAwMDIzMiIsInNjb3BlcyI6WyJyYW5raW5nczpyZWFkIl19"
                    + ".c9irL7lTHlqLyS2SP6VmpPbMRaDYNG2awh1nUDi0ryY";
    private static final Instant ISSUED_AT = Instant.parse("2026-12-04T00:00:00Z");

    @Test
    @DisplayName("고정 시각과 jti로 발급하면 point-service 계약 테스트의 토큰과 글자 하나까지 같다")
    void matchesPointServiceContract() {
        PointServiceTokenIssuer issuer =
                new PointServiceTokenIssuer(
                        CONTRACT_SECRET,
                        new ObjectMapper(),
                        Clock.fixed(ISSUED_AT, ZoneOffset.UTC),
                        () -> "00000000-0000-4000-8000-000000000132");

        assertThat(issuer.isConfigured()).isTrue();
        assertThat(issuer.issue(132L)).isEqualTo(CONTRACT_TOKEN);
    }

    @Test
    @DisplayName("랭킹 토큰도 고정 시각과 jti로 발급하면 point-service 계약 테스트의 토큰과 같다")
    void rankingTokenMatchesPointServiceContract() {
        PointServiceTokenIssuer issuer =
                new PointServiceTokenIssuer(
                        CONTRACT_SECRET,
                        new ObjectMapper(),
                        Clock.fixed(ISSUED_AT, ZoneOffset.UTC),
                        () -> "00000000-0000-4000-8000-000000000232");

        assertThat(issuer.issueRankingRead()).isEqualTo(RANKINGS_CONTRACT_TOKEN);
    }

    @Test
    @DisplayName("비밀값이 없으면 랭킹 토큰도 발급하지 않는다")
    void rankingTokenNeedsSecret() {
        PointServiceTokenIssuer issuer =
                new PointServiceTokenIssuer(
                        new PointLookupProperties("http://127.0.0.1:8081", ""), new ObjectMapper());

        assertThatThrownBy(issuer::issueRankingRead).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("요청마다 jti가 달라지고, 수명은 60초, 대상은 포인트 서비스다")
    void claims() {
        PointServiceTokenIssuer issuer =
                new PointServiceTokenIssuer(
                        new PointLookupProperties("", CONTRACT_SECRET), new ObjectMapper());

        String first = issuer.issue(7L);
        String second = issuer.issue(7L);
        String payload =
                new String(
                        Base64.getUrlDecoder().decode(first.split("\\.")[1]),
                        StandardCharsets.UTF_8);

        assertThat(first).isNotEqualTo(second);
        assertThat(payload)
                .contains("\"aud\":\"snowthing-point\"")
                .contains("\"sub\":\"7\"")
                .contains("\"scopes\":[\"points:read\"]");
    }

    @Test
    @DisplayName("비밀값이 없거나 32바이트보다 짧으면 조회를 끈 상태가 되고 발급하지 않는다")
    void shortSecretDisablesIssuer() {
        for (String secret : new String[] {"", "short-secret"}) {
            PointServiceTokenIssuer issuer =
                    new PointServiceTokenIssuer(
                            new PointLookupProperties("http://127.0.0.1:8081", secret),
                            new ObjectMapper());
            assertThat(issuer.isConfigured()).isFalse();
            assertThatThrownBy(() -> issuer.issue(1L)).isInstanceOf(IllegalStateException.class);
        }
    }
}
