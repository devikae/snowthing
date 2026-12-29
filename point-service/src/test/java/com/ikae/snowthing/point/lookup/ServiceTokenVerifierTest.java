package com.ikae.snowthing.point.lookup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** 단기 서명 토큰 검증 (IKA-132, 설계 01_point_sqs.md 4장). 스프링과 DB 없이 검증기만 본다. */
class ServiceTokenVerifierTest {

    private static final long NOW = 1_796_342_400L; // 2026-12-04T00:00:00Z

    private static ServiceTokenVerifier verifierAt(long epochSecond) {
        return new ServiceTokenVerifier(
                TestTokens.SECRET, Clock.fixed(Instant.ofEpochSecond(epochSecond), ZoneOffset.UTC));
    }

    private static String withClaim(String name, Object value) {
        Map<String, Object> claims = TestTokens.claims("132", NOW);
        claims.put(name, value);
        return TestTokens.sign(TestTokens.SECRET, TestTokens.header(), claims);
    }

    @Nested
    @DisplayName("백엔드와의 계약")
    class Contract {

        // 백엔드 PointServiceTokenIssuerTest가 같은 비밀값, 시각, jti로 만든 토큰과 글자 하나까지 같다.
        // 한쪽 형식만 바뀌면 두 테스트 중 하나가 깨진다.
        static final String CONTRACT_SECRET = "ika-132-contract-secret-0123456789abcdef";
        static final String CONTRACT_TOKEN =
                "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
                        + ".eyJpc3MiOiJzbm93dGhpbmctYmFja2VuZCIsImF1ZCI6InNub3d0aGluZy1wb2ludCIsInN1YiI6IjEzMiIsImlhdCI6MTc5NjM0MjQwMCwiZXhwIjoxNzk2MzQyNDYwLCJqdGkiOiIwMDAwMDAwMC0wMDAwLTQwMDAtODAwMC0wMDAwMDAwMDAxMzIiLCJzY29wZXMiOlsicG9pbnRzOnJlYWQiXX0"
                        + ".oVG2qnFKKXtLbuzXhAv5C9ApTT4owuSEGBQulVITwUk";

        @Test
        @DisplayName("백엔드가 발급한 토큰을 같은 회원 경로에서 통과시킨다")
        void acceptsBackendToken() {
            ServiceTokenVerifier verifier =
                    new ServiceTokenVerifier(
                            CONTRACT_SECRET,
                            Clock.fixed(Instant.ofEpochSecond(NOW + 30), ZoneOffset.UTC));

            assertThat(verifier.allows(CONTRACT_TOKEN, "132")).isTrue();
            assertThat(verifier.allows(CONTRACT_TOKEN, "133")).isFalse();
        }
    }

    @Test
    @DisplayName("서명, 대상, 권한, 회원, 시각이 모두 맞으면 통과한다")
    void validToken() {
        assertThat(verifierAt(NOW).allows(TestTokens.valid("132", NOW), "132")).isTrue();
        // 만료 1초 전까지 통과한다.
        assertThat(verifierAt(NOW + 59).allows(TestTokens.valid("132", NOW), "132")).isTrue();
    }

    @Test
    @DisplayName("토큰이 없거나 형식이 깨졌으면 거절한다")
    void missingOrMalformed() {
        ServiceTokenVerifier verifier = verifierAt(NOW);
        assertThat(verifier.allows(null, "132")).isFalse();
        assertThat(verifier.allows("", "132")).isFalse();
        assertThat(verifier.allows("a.b", "132")).isFalse();
        assertThat(verifier.allows("a.b.c.d", "132")).isFalse();
        assertThat(verifier.allows("!!!.@@@.###", "132")).isFalse();
        assertThat(verifier.allows(TestTokens.valid("132", NOW), null)).isFalse();
    }

    @Test
    @DisplayName("만료된 토큰과 너무 먼 미래에 발급된 토큰은 거절한다")
    void expiredOrFromFuture() {
        String token = TestTokens.valid("132", NOW);
        assertThat(verifierAt(NOW + 60).allows(token, "132")).isFalse();
        assertThat(verifierAt(NOW + 3600).allows(token, "132")).isFalse();
        // 시계 오차 5초까지는 미래 발급을 받아 준다. 그보다 앞서면 거절한다.
        assertThat(verifierAt(NOW - 5).allows(token, "132")).isTrue();
        assertThat(verifierAt(NOW - 6).allows(token, "132")).isFalse();
    }

    @Test
    @DisplayName("수명이 60초(+오차)보다 긴 토큰은 서명이 맞아도 거절한다")
    void lifetimeTooLong() {
        assertThat(verifierAt(NOW).allows(withClaim("exp", NOW + 3600), "132")).isFalse();
        assertThat(verifierAt(NOW).allows(withClaim("exp", NOW), "132")).isFalse();
        assertThat(verifierAt(NOW).allows(withClaim("iat", "1796342400"), "132")).isFalse();
    }

    @Test
    @DisplayName("다른 비밀값으로 서명했거나 서명을 바꿨으면 거절한다")
    void forgedSignature() {
        ServiceTokenVerifier verifier = verifierAt(NOW);
        String forged =
                TestTokens.sign(
                        "another-secret-that-is-long-enough-0123456789",
                        TestTokens.header(),
                        TestTokens.claims("132", NOW));
        assertThat(verifier.allows(forged, "132")).isFalse();

        String valid = TestTokens.valid("132", NOW);
        String flipped =
                valid.substring(0, valid.length() - 2) + (valid.endsWith("AA") ? "BB" : "AA");
        assertThat(verifier.allows(flipped, "132")).isFalse();

        // 서명 없는 토큰(alg none)
        Map<String, Object> none = TestTokens.header();
        none.put("alg", "none");
        String unsigned =
                TestTokens.encode(none)
                        + "."
                        + TestTokens.encode(TestTokens.claims("132", NOW))
                        + ".";
        assertThat(verifier.allows(unsigned, "132")).isFalse();
    }

    @Test
    @DisplayName("본문의 memberId를 바꾸면 서명이 깨지고, 다른 회원 경로에 쓰면 sub가 맞지 않아 거절한다")
    void tamperedMemberId() {
        ServiceTokenVerifier verifier = verifierAt(NOW);
        String valid = TestTokens.valid("132", NOW);
        String[] parts = valid.split("\\.");
        String swappedBody = TestTokens.encode(TestTokens.claims("133", NOW));
        assertThat(verifier.allows(parts[0] + "." + swappedBody + "." + parts[2], "133")).isFalse();
        assertThat(verifier.allows(valid, "133")).isFalse();
        assertThat(verifier.allows(valid, "0132")).isFalse();
    }

    @Test
    @DisplayName("다른 용도(봇 위임 토큰의 aud와 scope, 다른 발급자)는 같은 비밀값으로 서명돼도 거절한다")
    void otherPurpose() {
        ServiceTokenVerifier verifier = verifierAt(NOW);
        assertThat(verifier.allows(withClaim("aud", "snowthing-mcp"), "132")).isFalse();
        assertThat(verifier.allows(withClaim("iss", "someone-else"), "132")).isFalse();
        assertThat(verifier.allows(withClaim("scopes", List.of("snowthing:read")), "132"))
                .isFalse();
        assertThat(verifier.allows(withClaim("scopes", "points:read"), "132")).isFalse();
        assertThat(verifier.allows(withClaim("jti", ""), "132")).isFalse();

        Map<String, Object> notJwt = TestTokens.header();
        notJwt.put("typ", "at+jwt");
        assertThat(
                        verifier.allows(
                                TestTokens.sign(
                                        TestTokens.SECRET, notJwt, TestTokens.claims("132", NOW)),
                                "132"))
                .isFalse();
    }

    @Test
    @DisplayName("비밀값이 없거나 32바이트보다 짧으면 어떤 토큰도 통과시키지 않는다")
    void missingSecretRejectsEverything() {
        Clock clock = Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);
        String shortSecret = "short-secret";
        String signedWithShort =
                TestTokens.sign(shortSecret, TestTokens.header(), TestTokens.claims("132", NOW));

        assertThat(new ServiceTokenVerifier(shortSecret, clock).allows(signedWithShort, "132"))
                .isFalse();
        assertThat(new ServiceTokenVerifier("", clock).allows(TestTokens.valid("132", NOW), "132"))
                .isFalse();
        assertThat(
                        new ServiceTokenVerifier(null, clock)
                                .allows(TestTokens.valid("132", NOW), "132"))
                .isFalse();
    }

    @Nested
    @DisplayName("주간 랭킹 토큰 (IKA-232)")
    class Rankings {

        // 백엔드 PointServiceTokenIssuerTest.rankingContract가 같은 비밀값, 시각, jti로 만든 토큰과 글자 하나까지 같다.
        static final String RANKING_CONTRACT_TOKEN =
                "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
                        + ".eyJpc3MiOiJzbm93dGhpbmctYmFja2VuZCIsImF1ZCI6InNub3d0aGluZy1wb2ludCIsInN1YiI6InJhbmtpbmdzIiwiaWF0IjoxNzk2MzQyNDAwLCJleHAiOjE3OTYzNDI0NjAsImp0aSI6IjAwMDAwMDAwLTAwMDAtNDAwMC04MDAwLTAwMDAwMDAwMDIzMiIsInNjb3BlcyI6WyJyYW5raW5nczpyZWFkIl19"
                        + ".c9irL7lTHlqLyS2SP6VmpPbMRaDYNG2awh1nUDi0ryY";

        @Test
        @DisplayName("백엔드가 발급한 랭킹 토큰을 통과시키고, 그 토큰으로는 잔액을 읽지 못한다")
        void acceptsBackendRankingToken() {
            ServiceTokenVerifier verifier =
                    new ServiceTokenVerifier(
                            Contract.CONTRACT_SECRET,
                            Clock.fixed(Instant.ofEpochSecond(NOW + 30), ZoneOffset.UTC));

            assertThat(verifier.allowsRankings(RANKING_CONTRACT_TOKEN)).isTrue();
            assertThat(verifier.allows(RANKING_CONTRACT_TOKEN, "132")).isFalse();
            assertThat(verifier.allows(RANKING_CONTRACT_TOKEN, "rankings")).isFalse();
            // 반대로 잔액 토큰으로는 랭킹을 읽지 못한다.
            assertThat(verifier.allowsRankings(Contract.CONTRACT_TOKEN)).isFalse();
        }

        @Test
        @DisplayName("scope와 sub가 둘 다 맞아야 한다. 하나만 맞으면 거절한다")
        void scopeAndSubjectBothRequired() {
            ServiceTokenVerifier verifier = verifierAt(NOW);
            assertThat(verifier.allowsRankings(TestTokens.validRankings(NOW))).isTrue();

            Map<String, Object> wrongSubject = TestTokens.rankingClaims(NOW);
            wrongSubject.put("sub", "132");
            assertThat(
                            verifier.allowsRankings(
                                    TestTokens.sign(
                                            TestTokens.SECRET, TestTokens.header(), wrongSubject)))
                    .isFalse();

            Map<String, Object> pointScope = TestTokens.rankingClaims(NOW);
            pointScope.put("scopes", List.of("points:read"));
            assertThat(
                            verifier.allowsRankings(
                                    TestTokens.sign(
                                            TestTokens.SECRET, TestTokens.header(), pointScope)))
                    .isFalse();
        }

        @Test
        @DisplayName("서명, 만료, 대상 검사는 잔액 토큰과 같다")
        void sameBaseChecks() {
            assertThat(verifierAt(NOW + 60).allowsRankings(TestTokens.validRankings(NOW)))
                    .isFalse();
            Map<String, Object> otherAudience = TestTokens.rankingClaims(NOW);
            otherAudience.put("aud", "snowthing-mcp");
            assertThat(
                            verifierAt(NOW)
                                    .allowsRankings(
                                            TestTokens.sign(
                                                    TestTokens.SECRET,
                                                    TestTokens.header(),
                                                    otherAudience)))
                    .isFalse();
            assertThat(
                            verifierAt(NOW)
                                    .allowsRankings(
                                            TestTokens.sign(
                                                    "another-secret-0123456789abcdef-xyz",
                                                    TestTokens.header(),
                                                    TestTokens.rankingClaims(NOW))))
                    .isFalse();
            assertThat(verifierAt(NOW).allowsRankings(null)).isFalse();
        }
    }
}
