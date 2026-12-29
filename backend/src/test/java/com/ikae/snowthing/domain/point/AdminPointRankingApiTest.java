package com.ikae.snowthing.domain.point;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.apitoken.dto.ApiTokenCreateRequest;
import com.ikae.snowthing.domain.apitoken.service.ApiTokenService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.point.lookup.PointRankingClient;
import com.ikae.snowthing.domain.point.lookup.PointRankingClient.Entry;
import com.ikae.snowthing.domain.point.lookup.PointRankingClient.RankingBody;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 관리자 주간 포인트 랭킹 API (IKA-232). 포인트 서비스 호출은 PointRankingClient를 바꿔 끼워 흉내 낸다. 호출 자체는
 * PointRankingClientTest가 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminPointRankingApiTest {

    private static final String URL = "/api/v1/admin/points/rankings/weekly";
    private static final LocalDate WEEK = LocalDate.of(2026, 12, 14);

    @Autowired private MockMvc mockMvc;
    @Autowired private MemberRepository members;
    @Autowired private ApiTokenService apiTokens;
    @MockitoBean private PointRankingClient client;

    private Member admin;
    private Member user;
    private Member withdrawn;

    @BeforeEach
    void setUp() {
        String unique = UUID.randomUUID().toString();
        admin = save(unique, "a", Role.ROLE_ADMIN, MemberStatus.ACTIVE);
        user = save(unique, "u", Role.ROLE_USER, MemberStatus.ACTIVE);
        withdrawn = save(unique, "w", Role.ROLE_USER, MemberStatus.WITHDRAWN);
    }

    @Test
    @DisplayName("관리자는 순위를 읽고, 닉네임과 publicId가 붙으며 내부 회원 번호는 응답에 없다")
    void adminReadsRankingWithNicknames() throws Exception {
        long missing = Long.MAX_VALUE - 7;
        when(client.fetch(20, null, null))
                .thenReturn(
                        Optional.of(
                                new RankingBody(
                                        WEEK,
                                        WEEK.plusDays(6),
                                        "redis",
                                        List.of(
                                                new Entry(1L, user.getId(), 30),
                                                new Entry(2L, withdrawn.getId(), 20),
                                                new Entry(2L, missing, 20)),
                                        null)));

        mockMvc.perform(get(URL).with(user(new CustomUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.source").value("redis"))
                .andExpect(jsonPath("$.weekStart").value("2026-12-14"))
                .andExpect(jsonPath("$.weekEnd").value("2026-12-20"))
                .andExpect(jsonPath("$.entries.length()").value(3))
                .andExpect(jsonPath("$.entries[0].rank").value(1))
                .andExpect(jsonPath("$.entries[0].publicId").value(user.getPublicId()))
                .andExpect(jsonPath("$.entries[0].nickname").value(user.getNickname()))
                .andExpect(jsonPath("$.entries[0].points").value(30))
                .andExpect(jsonPath("$.entries[0].memberId").doesNotExist())
                .andExpect(jsonPath("$.entries[1].rank").value(2))
                .andExpect(jsonPath("$.entries[1].publicId").doesNotExist())
                .andExpect(jsonPath("$.entries[1].nickname").value(Member.WITHDRAWN_NICKNAME))
                .andExpect(jsonPath("$.entries[2].rank").value(2))
                .andExpect(jsonPath("$.entries[2].nickname").value(Member.WITHDRAWN_NICKNAME))
                .andExpect(jsonPath("$.member").doesNotExist());
    }

    @Test
    @DisplayName("publicId로 한 회원의 순위를 묻고, limit은 1~100으로 맞추고, 지난 주를 고를 수 있다")
    void memberRankLimitAndWeek() throws Exception {
        LocalDate lastWeek = WEEK.minusWeeks(1);
        when(client.fetch(100, user.getId(), lastWeek))
                .thenReturn(
                        Optional.of(
                                new RankingBody(
                                        lastWeek,
                                        lastWeek.plusDays(6),
                                        "database",
                                        List.of(),
                                        new Entry(null, user.getId(), 0))));

        mockMvc.perform(
                        get(URL).param("limit", "500")
                                .param("publicId", user.getPublicId())
                                .param("weekStart", lastWeek.toString())
                                .with(user(new CustomUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("database"))
                .andExpect(jsonPath("$.member.rank").doesNotExist())
                .andExpect(jsonPath("$.member.publicId").value(user.getPublicId()))
                .andExpect(jsonPath("$.member.points").value(0));
        verify(client).fetch(100, user.getId(), lastWeek);

        when(client.fetch(eq(1), isNull(), isNull())).thenReturn(Optional.empty());
        mockMvc.perform(get(URL).param("limit", "0").with(user(new CustomUserDetails(admin))))
                .andExpect(status().isOk());
        verify(client).fetch(1, null, null);
    }

    @Test
    @DisplayName("포인트 서비스가 답하지 않으면 200으로 available false와 이번 주 날짜를 준다")
    void unavailable() throws Exception {
        when(client.fetch(anyInt(), any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(get(URL).with(user(new CustomUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.source").doesNotExist())
                .andExpect(jsonPath("$.weekStart").isNotEmpty())
                .andExpect(jsonPath("$.entries.length()").value(0));
    }

    @Test
    @DisplayName("월요일이 아닌 weekStart는 400, 없는 publicId는 404이고 포인트 서비스를 부르지 않는다")
    void badInput() throws Exception {
        mockMvc.perform(
                        get(URL).param("weekStart", "2026-12-15")
                                .with(user(new CustomUserDetails(admin))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(
                        get(URL).param("publicId", UUID.randomUUID().toString())
                                .with(user(new CustomUserDetails(admin))))
                .andExpect(status().isNotFound());
        verify(client, never()).fetch(anyInt(), any(), any());
    }

    @Test
    @DisplayName("비로그인 401, 일반 회원 403. 공개 전이라 관리자만 읽는다")
    void notPublic() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL).with(user(new CustomUserDetails(user))))
                .andExpect(status().isForbidden());
        verify(client, never()).fetch(anyInt(), any(), any());
    }

    @Test
    @DisplayName("관리자 API 토큰은 READ 범위면 읽고, DRAFT 범위만 있으면 403이다")
    void apiTokenNeedsReadScope() throws Exception {
        when(client.fetch(anyInt(), any(), any())).thenReturn(Optional.empty());
        String read = token("READ");
        String draft = token("DRAFT");

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + read))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + draft))
                .andExpect(status().isForbidden());
        // 허용 경로는 정확히 이 주소 하나다.
        mockMvc.perform(get(URL + "/x").header(HttpHeaders.AUTHORIZATION, "Bearer " + read))
                .andExpect(status().isForbidden());
    }

    private String token(String scope) {
        return apiTokens
                .create(
                        admin.getId(),
                        new ApiTokenCreateRequest("ranking-" + scope, List.of(scope), 1))
                .token();
    }

    private Member save(String unique, String suffix, Role role, MemberStatus status) {
        return members.save(
                Member.builder()
                        .publicId(UUID.randomUUID().toString())
                        .email(unique + "-" + suffix + "@example.com")
                        .nickname((suffix + unique).substring(0, 12))
                        .role(role)
                        .status(status)
                        .build());
    }
}
