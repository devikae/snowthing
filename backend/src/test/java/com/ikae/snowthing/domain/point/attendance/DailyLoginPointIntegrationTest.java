package com.ikae.snowthing.domain.point.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.ikae.snowthing.domain.apitoken.dto.ApiTokenCreateRequest;
import com.ikae.snowthing.domain.apitoken.service.ApiTokenService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.point.relay.PointEventMessage;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 하루 첫 로그인 적재를 실제 요청과 point_outbox로 본다 (IKA-232). 쓰기는 작업 스레드에서 자동 커밋으로 끝나므로 테스트 트랜잭션을 쓰지 않고 만든 행을
 * 직접 지운다.
 */
@SpringBootTest(properties = "snowthing.point.attendance.enabled=true")
@AutoConfigureMockMvc
class DailyLoginPointIntegrationTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String ME = "/api/v1/members/me/points";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MemberRepository members;
    @Autowired private ApiTokenService apiTokens;

    private final List<Long> memberIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long id : memberIds) {
            jdbc.update("DELETE FROM point_outbox WHERE member_id = ?", id);
            jdbc.update("DELETE FROM api_token WHERE member_id = ?", id);
            jdbc.update("DELETE FROM member WHERE member_id = ?", id);
        }
    }

    @Test
    @DisplayName("로그인한 회원이 여러 번 불러도 오늘 DAILY_LOGIN 행은 하나이고, eventId는 회원과 KST 날짜로 정해진다")
    void firstRequestOfTheDayWritesOneRow() throws Exception {
        Member member = save(Role.ROLE_USER, MemberStatus.ACTIVE);
        LocalDate today = LocalDate.now(KST);

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get(ME).with(user(new CustomUserDetails(member))))
                    .andExpect(status().isOk());
        }

        Map<String, Object> row = awaitRow(member.getId());
        assertThat(row.get("event_id"))
                .isEqualTo(PointOutboxWriter.dailyLoginEventId(member.getId(), today));
        assertThat(row.get("event_type")).isEqualTo("DAILY_LOGIN");
        assertThat(((Number) row.get("comment_id")).longValue()).isZero();
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(((LocalDateTime) row.get("occurred_at")).toLocalDate()).isEqualTo(today);
        Thread.sleep(200);
        assertThat(count(member.getId())).isEqualTo(1);

        String body =
                new PointEventMessage(
                                1L,
                                (String) row.get("event_id"),
                                "DAILY_LOGIN",
                                member.getId(),
                                0L,
                                (LocalDateTime) row.get("occurred_at"),
                                1)
                        .body();
        assertThat(body).doesNotContain("commentId").contains("\"type\":\"DAILY_LOGIN\"");
    }

    @Test
    @DisplayName("관리자 API 토큰 요청, 정지된 회원, 비로그인 요청은 출석으로 세지 않는다")
    void onlyHumanSessionsCount() throws Exception {
        Member admin = save(Role.ROLE_ADMIN, MemberStatus.ACTIVE);
        Member suspended = save(Role.ROLE_USER, MemberStatus.SUSPENDED);
        String token =
                apiTokens
                        .create(
                                admin.getId(),
                                new ApiTokenCreateRequest("attendance", List.of("READ"), 1))
                        .token();

        mockMvc.perform(
                        get("/api/v1/admin/points/rankings/weekly")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get(ME).with(user(new CustomUserDetails(suspended))));
        mockMvc.perform(get("/api/v1/posts"));
        Thread.sleep(500);
        assertThat(count(admin.getId())).isZero();
        assertThat(count(suspended.getId())).isZero();

        // 같은 관리자가 세션으로 오면 센다.
        mockMvc.perform(get(ME).with(user(new CustomUserDetails(admin))))
                .andExpect(status().isOk());
        awaitRow(admin.getId());
    }

    private Map<String, Object> awaitRow(long memberId) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            List<Map<String, Object>> rows =
                    jdbc.queryForList(
                            "SELECT event_id, event_type, comment_id, status, occurred_at"
                                    + " FROM point_outbox WHERE member_id = ?",
                            memberId);
            if (!rows.isEmpty()) {
                return rows.get(0);
            }
            Thread.sleep(20);
        }
        throw new AssertionError("no DAILY_LOGIN row for member " + memberId);
    }

    private int count(long memberId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM point_outbox WHERE member_id = ? AND event_type = 'DAILY_LOGIN'",
                Integer.class,
                memberId);
    }

    private Member save(Role role, MemberStatus status) {
        String unique = UUID.randomUUID().toString();
        Member member =
                members.save(
                        Member.builder()
                                .publicId(UUID.randomUUID().toString())
                                .email(unique + "@example.com")
                                .nickname(("d" + unique).substring(0, 12))
                                .role(role)
                                .status(status)
                                .build());
        memberIds.add(member.getId());
        return member;
    }
}
