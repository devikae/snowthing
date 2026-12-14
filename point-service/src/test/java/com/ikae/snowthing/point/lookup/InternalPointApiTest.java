package com.ikae.snowthing.point.lookup;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 내부 잔액 조회 API (IKA-132). 실제 시험 DB의 point_account를 읽고, 토큰이 맞지 않으면 잔액을 내주지 않는지 본다. */
@SpringBootTest(properties = "snowthing.point.token-secret=" + TestTokens.SECRET)
@AutoConfigureMockMvc
class InternalPointApiTest {

    private static final long MEMBER = 9_132_001L;
    private static final long EMPTY_MEMBER = 9_132_002L;

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        cleanUp();
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql(
                        "INSERT INTO point_account (member_id, balance, created_at, updated_at)"
                                + " VALUES (?, 40, ?, ?)")
                .params(MEMBER, now, now)
                .update();
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM point_account WHERE member_id IN (?, ?)")
                .params(MEMBER, EMPTY_MEMBER)
                .update();
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    private ResultActions call(long memberId, String authorization) throws Exception {
        var request = get("/internal/points/{memberId}", memberId);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return mockMvc.perform(request);
    }

    private static void assertRejected(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized()).andExpect(content().string(""));
    }

    @Test
    @DisplayName("올바른 토큰이면 잔액을 돌려준다")
    void returnsBalance() throws Exception {
        call(MEMBER, "Bearer " + TestTokens.valid(String.valueOf(MEMBER), now()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberId").value(MEMBER))
                .andExpect(jsonPath("$.balance").value(40));
    }

    @Test
    @DisplayName("아직 적립이 없는 회원은 0점이다")
    void zeroWithoutAccount() throws Exception {
        call(EMPTY_MEMBER, "Bearer " + TestTokens.valid(String.valueOf(EMPTY_MEMBER), now()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberId").value(EMPTY_MEMBER))
                .andExpect(jsonPath("$.balance").value(0));
    }

    @Test
    @DisplayName("토큰 없음, Bearer가 아닌 헤더는 본문 없는 401이다")
    void missingToken() throws Exception {
        assertRejected(call(MEMBER, null));
        assertRejected(call(MEMBER, TestTokens.valid(String.valueOf(MEMBER), now())));
        assertRejected(call(MEMBER, "Basic dXNlcjpwYXNz"));
    }

    @Test
    @DisplayName("만료, 위조, 다른 용도, 다른 회원의 토큰은 본문 없는 401이다")
    void invalidTokens() throws Exception {
        String member = String.valueOf(MEMBER);
        assertRejected(call(MEMBER, "Bearer " + TestTokens.valid(member, now() - 120)));
        assertRejected(
                call(
                        MEMBER,
                        "Bearer "
                                + TestTokens.sign(
                                        "another-secret-that-is-long-enough-0123456789",
                                        TestTokens.header(),
                                        TestTokens.claims(member, now()))));
        Map<String, Object> bot = TestTokens.claims(member, now());
        bot.put("aud", "snowthing-mcp");
        assertRejected(
                call(
                        MEMBER,
                        "Bearer " + TestTokens.sign(TestTokens.SECRET, TestTokens.header(), bot)));
        // 다른 회원(EMPTY_MEMBER)용 토큰으로 MEMBER의 잔액을 읽으려는 경우
        assertRejected(
                call(MEMBER, "Bearer " + TestTokens.valid(String.valueOf(EMPTY_MEMBER), now())));
    }

    @Test
    @DisplayName("헬스체크는 토큰 없이 열려 있다")
    void healthStaysPublic() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
