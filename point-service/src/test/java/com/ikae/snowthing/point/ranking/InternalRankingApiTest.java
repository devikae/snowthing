package com.ikae.snowthing.point.ranking;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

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

import com.ikae.snowthing.point.lookup.RankingTokens;

/** 내부 주간 랭킹 API (IKA-232). 플래그 기본값(꺼짐)이라 DB 집계로 답한다. 토큰이 랭킹 전용이 아니면 거절한다. */
@SpringBootTest(properties = "snowthing.point.token-secret=" + RankingTokens.SECRET)
@AutoConfigureMockMvc
class InternalRankingApiTest {

    private static final RankingWeek WEEK = new RankingWeek(LocalDate.of(2026, 12, 7));

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        clear();
        LocalDateTime start = WEEK.startAt();
        RankingTestSupport.insertHistory(jdbc, 81, 10, start.plusHours(1));
        RankingTestSupport.insertHistory(jdbc, 81, 10, start.plusHours(2));
        RankingTestSupport.insertHistory(jdbc, 82, 10, start.plusHours(3));
        RankingTestSupport.insertHistory(jdbc, 83, 0, start.plusHours(3));
    }

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql("DELETE FROM point_account WHERE member_id = 81").update();
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    @Test
    @DisplayName("랭킹 토큰이면 지난주를 골라 순위와 내 순위를 돌려준다. 플래그가 꺼져 있으면 DB로 답한다")
    void returnsRanking() throws Exception {
        mockMvc.perform(
                        get("/internal/rankings/weekly")
                                .param("limit", "5")
                                .param("memberId", "82")
                                .param("weekStart", "2026-12-07")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + RankingTokens.rankings(now())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weekStart").value("2026-12-07"))
                .andExpect(jsonPath("$.weekEnd").value("2026-12-13"))
                .andExpect(jsonPath("$.source").value("database"))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].rank").value(1))
                .andExpect(jsonPath("$.entries[0].memberId").value(81))
                .andExpect(jsonPath("$.entries[0].points").value(20))
                .andExpect(jsonPath("$.entries[1].memberId").value(82))
                .andExpect(jsonPath("$.member.rank").value(2))
                .andExpect(jsonPath("$.member.points").value(10));
    }

    @Test
    @DisplayName("토큰 없음, 잔액 토큰, 위조 토큰은 본문 없는 401이다")
    void rejectsWrongTokens() throws Exception {
        mockMvc.perform(get("/internal/rankings/weekly"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(
                        get("/internal/rankings/weekly")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + RankingTokens.points("82", now())))
                .andExpect(status().isUnauthorized());
        String token = RankingTokens.rankings(now());
        mockMvc.perform(
                        get("/internal/rankings/weekly")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token.substring(0, token.length() - 2) + "xx"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("랭킹 토큰으로는 잔액 API를 읽지 못한다(주소에 ../를 섞어도 실제 경로로 판정한다)")
    void rankingTokenCannotReadBalance() throws Exception {
        String bearer = "Bearer " + RankingTokens.rankings(now());
        mockMvc.perform(get("/internal/points/81").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(
                        get("/internal/rankings/../points/81")
                                .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("weekStart가 월요일이 아니거나 날짜가 아니면 400이다")
    void invalidWeek() throws Exception {
        String bearer = "Bearer " + RankingTokens.rankings(now());
        mockMvc.perform(
                        get("/internal/rankings/weekly")
                                .param("weekStart", "2026-12-08")
                                .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest());
        mockMvc.perform(
                        get("/internal/rankings/weekly")
                                .param("weekStart", "not-a-date")
                                .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest());
    }
}
