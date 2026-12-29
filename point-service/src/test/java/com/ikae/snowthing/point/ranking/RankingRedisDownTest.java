package com.ikae.snowthing.point.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import com.ikae.snowthing.point.account.AccrualOutcome;
import com.ikae.snowthing.point.account.CommentAccrual;
import com.ikae.snowthing.point.account.PointLedger;
import com.ikae.snowthing.point.ranking.WeeklyRanking.Source;

/** 레디스가 없을 때 (IKA-232). 아무도 듣지 않는 포트에 붙인다. 적립은 그대로 성공하고, 랭킹은 DB로 답하고, 헬스체크는 UP이다(레디스 지표를 껐다). */
@SpringBootTest(
        properties = {
            "snowthing.point.ranking.enabled=true",
            "spring.data.redis.port=1",
            "spring.data.redis.timeout=200ms",
            "spring.data.redis.connect-timeout=200ms"
        })
@AutoConfigureMockMvc
class RankingRedisDownTest {

    private static final RankingWeek WEEK = new RankingWeek(LocalDate.of(2026, 12, 7));

    @Autowired private PointLedger ledger;
    @Autowired private WeeklyRankingService ranking;
    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mockMvc;

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM point_history").update();
        jdbc.sql("DELETE FROM point_daily_accrual").update();
        jdbc.sql("DELETE FROM point_account").update();
    }

    @Test
    @DisplayName("레디스가 죽어도 적립은 커밋되고, 랭킹은 DB 집계로 답한다")
    void accrualSucceedsAndReadFallsBack() {
        OffsetDateTime at = OffsetDateTime.of(2026, 12, 7, 10, 0, 0, 0, ZoneOffset.ofHours(9));

        assertThat(ranking.rebuild(WEEK)).isFalse();
        assertThat(ledger.accrueComment(new CommentAccrual(UUID.randomUUID(), 70, 1, at)))
                .isEqualTo(AccrualOutcome.ACCRUED);
        assertThat(ledger.accrueComment(new CommentAccrual(UUID.randomUUID(), 70, 2, at)))
                .isEqualTo(AccrualOutcome.ACCRUED);

        WeeklyRanking result = ranking.read(WEEK, 10, 70L);
        assertThat(result.source()).isEqualTo(Source.DATABASE);
        assertThat(result.member().points()).isEqualTo(20);
        assertThat(
                        jdbc.sql("SELECT balance FROM point_account WHERE member_id = 70")
                                .query(Long.class)
                                .single())
                .isEqualTo(20);
    }

    @Test
    @DisplayName("레디스가 죽어도 헬스체크는 UP이다")
    void healthStaysUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}
