package com.ikae.snowthing.domain.operation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.entity.ResortCountry;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.operation.entity.Lift;
import com.ikae.snowthing.domain.operation.repository.LiftRepository;
import com.ikae.snowthing.domain.slope.entity.Slope;
import com.ikae.snowthing.domain.slope.entity.SlopeDifficulty;
import com.ikae.snowthing.domain.slope.repository.SlopeRepository;

/** 리프트와 슬로프 운행 상태 통합 테스트 (IKA-233). 실제 보안 설정과 로그인 세션으로 권한, 저장, 이력, 공개 조회, stale을 본다. */
@SpringBootTest
@AutoConfigureMockMvc
class ResortOperationIntegrationTest {

    private static final String PASSWORD = "Password123!";
    private static final String PUBLIC = "/api/v1/public/resort-operations";
    private static final String ADMIN = "/api/v1/admin/resort-operations";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private MemberRepository members;
    @Autowired private ResortRepository resorts;
    @Autowired private SlopeRepository slopes;
    @Autowired private LiftRepository lifts;

    private final List<Long> memberIds = new ArrayList<>();
    private final List<Long> resortIds = new ArrayList<>();
    private Resort resort;
    private Resort otherResort;
    private Slope slopeA;
    private Slope slopeB;
    private Slope otherSlope;
    private Lift lift;
    private Member admin;
    private MockHttpSession adminSession;
    private MockHttpSession userSession;

    @BeforeEach
    void setUp() throws Exception {
        resort = resort();
        otherResort = resort();
        slopeA = slope(resort, "레드", 1);
        slopeB = slope(resort, "블루", 2);
        otherSlope = slope(otherResort, "그린", 1);
        lift = lifts.save(Lift.builder().resort(resort).name("레드 리프트").displayOrder(1).build());
        admin = member("adm", Role.ROLE_ADMIN);
        adminSession = login(admin);
        userSession = login(member("usr", Role.ROLE_USER));
    }

    @AfterEach
    void tearDown() {
        for (Long resortId : resortIds) {
            jdbc.update("DELETE FROM facility_operation_history WHERE resort_id = ?", resortId);
            jdbc.update("DELETE FROM facility_operation WHERE resort_id = ?", resortId);
            jdbc.update("DELETE FROM lift WHERE resort_id = ?", resortId);
            jdbc.update("DELETE FROM slope WHERE resort_id = ?", resortId);
            jdbc.update("DELETE FROM resort WHERE resort_id = ?", resortId);
        }
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM admin_action_log WHERE actor_member_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
    }

    @Test
    @DisplayName("공개 조회는 로그인 없이 200이고 캐시 헤더가 있으며, 넣은 적 없는 시설은 UNKNOWN과 stale이다")
    void publicReadWithoutLogin() throws Exception {
        mockMvc.perform(get(PUBLIC + "/" + resort.getCode()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                .andExpect(header().string("Cache-Control", containsString("public")))
                .andExpect(jsonPath("$.resortCode").value(resort.getCode()))
                .andExpect(jsonPath("$.latitude").value(37.5))
                .andExpect(jsonPath("$.stale").value(true))
                .andExpect(jsonPath("$.lastUpdatedAt").doesNotExist())
                .andExpect(jsonPath("$.totalSlopeCount").value(2))
                .andExpect(jsonPath("$.totalLiftCount").value(1))
                .andExpect(jsonPath("$.slopes[0].name").value("레드"))
                .andExpect(jsonPath("$.slopes[0].dayStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.lifts[0].name").value("레드 리프트"));
        mockMvc.perform(get(PUBLIC))
                .andExpect(status().isOk())
                .andExpect(header().exists("Cache-Control"))
                .andExpect(jsonPath("$.generatedAt").exists());
    }

    @Test
    @DisplayName("관리자 조회와 저장은 일반 회원 403, 비로그인 401이고 값이 바뀌지 않는다")
    void adminApisAreAdminOnly() throws Exception {
        mockMvc.perform(get(ADMIN).session(userSession)).andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        mockMvc.perform(save(change("SLOPE", slopeA.getId(), "OPEN", null)).session(userSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(save(change("SLOPE", slopeA.getId(), "OPEN", null)))
                .andExpect(status().isUnauthorized());
        assertThat(count("facility_operation")).isZero();
        mockMvc.perform(get(ADMIN + "/" + resort.getCode()).session(adminSession))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("관리자가 바꾸면 공개 조회에 바로 보이고 이력과 조치 기록이 남는다. 관리자 닉네임은 공개 응답에 없다")
    void adminSaveShowsOnPublicRead() throws Exception {
        mockMvc.perform(
                        save(
                                        change("SLOPE", slopeA.getId(), "OPEN", "CLOSED"),
                                        change("LIFT", lift.getId(), "CLOSED", null, "강풍"))
                                .session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openSlopeCount").value(1))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.slopes[0].updatedBy").value(admin.getNickname()))
                .andExpect(jsonPath("$.lifts[0].reason").value("강풍"));

        mockMvc.perform(get(PUBLIC + "/" + resort.getCode()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.lastUpdatedAt").exists())
                .andExpect(jsonPath("$.openSlopeCount").value(1))
                .andExpect(jsonPath("$.openLiftCount").value(0))
                .andExpect(jsonPath("$.slopes[0].dayStatus").value("OPEN"))
                .andExpect(jsonPath("$.slopes[0].nightStatus").value("CLOSED"))
                .andExpect(jsonPath("$.slopes[0].stale").value(false))
                .andExpect(jsonPath("$.slopes[0].updatedBy").doesNotExist())
                .andExpect(jsonPath("$.slopes[1].dayStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.lifts[0].dayStatus").value("CLOSED"))
                .andExpect(jsonPath("$.lifts[0].nightStatus").value("UNKNOWN"));

        assertThat(count("facility_operation_history")).isEqualTo(2);
        Integer logs =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM admin_action_log WHERE actor_member_id = ?"
                                + " AND action = 'RESORT_OPERATION_UPDATE' AND target_type = 'RESORT_OPERATION'",
                        Integer.class,
                        admin.getId());
        assertThat(logs).isEqualTo(1);
        Long changedBy =
                jdbc.queryForObject(
                        "SELECT updated_by_member_id FROM facility_operation WHERE facility_type = 'SLOPE'"
                                + " AND facility_id = ?",
                        Long.class,
                        slopeA.getId());
        assertThat(changedBy).isEqualTo(admin.getId());
    }

    @Test
    @DisplayName("같은 값을 다시 보내면 이력이 늘지 않고, 값이 바뀌면 한 줄 더 쌓인다")
    void sameValueDoesNotAddHistory() throws Exception {
        mockMvc.perform(save(change("SLOPE", slopeA.getId(), "OPEN", null)).session(adminSession))
                .andExpect(status().isOk());
        mockMvc.perform(save(change("SLOPE", slopeA.getId(), "OPEN", null)).session(adminSession))
                .andExpect(status().isOk());
        assertThat(count("facility_operation_history")).isEqualTo(1);
        mockMvc.perform(
                        save(change("SLOPE", slopeA.getId(), "PREPARING", null))
                                .session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slopes[0].dayStatus").value("PREPARING"));
        assertThat(count("facility_operation_history")).isEqualTo(2);
        assertThat(count("facility_operation")).isEqualTo(1);
    }

    @Test
    @DisplayName("전체 운행처럼 모든 시설을 한 번에 바꿀 수 있다")
    void bulkOpen() throws Exception {
        mockMvc.perform(
                        save(
                                        change("SLOPE", slopeA.getId(), "OPEN", null),
                                        change("SLOPE", slopeB.getId(), "OPEN", null),
                                        change("LIFT", lift.getId(), "OPEN", null))
                                .session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openSlopeCount").value(2))
                .andExpect(jsonPath("$.openLiftCount").value(1));
    }

    @Test
    @DisplayName("다른 리조트 슬로프나 같은 대상 두 번은 400이고 아무것도 저장하지 않는다")
    void foreignOrDuplicatedTargetIsRejected() throws Exception {
        mockMvc.perform(
                        save(
                                        change("SLOPE", slopeA.getId(), "OPEN", null),
                                        change("SLOPE", otherSlope.getId(), "OPEN", null))
                                .session(adminSession))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ADMIN_018"));
        mockMvc.perform(
                        save(
                                        change("SLOPE", slopeA.getId(), "OPEN", null),
                                        change("SLOPE", slopeA.getId(), "CLOSED", null))
                                .session(adminSession))
                .andExpect(status().isBadRequest());
        mockMvc.perform(save(change("LIFT", Long.MAX_VALUE, "OPEN", null)).session(adminSession))
                .andExpect(status().isBadRequest());
        assertThat(count("facility_operation")).isZero();
    }

    @Test
    @DisplayName("없는 리조트나 해외 리조트는 404다")
    void unknownResortIsNotFound() throws Exception {
        mockMvc.perform(get(PUBLIC + "/NO_SUCH_RESORT")).andExpect(status().isNotFound());
        Resort japan =
                resorts.save(
                        Resort.builder()
                                .name("해외-" + UUID.randomUUID().toString().substring(0, 8))
                                .regionName("홋카이도")
                                .code("T_JP_" + UUID.randomUUID().toString().substring(0, 8))
                                .displayOrder(999)
                                .active(true)
                                .country(ResortCountry.JP)
                                .build());
        resortIds.add(japan.getId());
        mockMvc.perform(get(PUBLIC + "/" + japan.getCode())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("어제 바꾼 값은 stale이고 오늘 바꾸면 풀린다")
    void yesterdayIsStale() throws Exception {
        LocalDateTime yesterday = LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(1);
        jdbc.update(
                "INSERT INTO facility_operation (resort_id, facility_type, facility_id, day_status,"
                        + " updated_at) VALUES (?, 'SLOPE', ?, 'OPEN', ?)",
                resort.getId(),
                slopeA.getId(),
                yesterday);
        mockMvc.perform(get(PUBLIC + "/" + resort.getCode()))
                .andExpect(jsonPath("$.stale").value(true))
                .andExpect(jsonPath("$.slopes[0].dayStatus").value("OPEN"))
                .andExpect(jsonPath("$.slopes[0].stale").value(true));
        mockMvc.perform(save(change("SLOPE", slopeB.getId(), "CLOSED", null)).session(adminSession))
                .andExpect(status().isOk());
        mockMvc.perform(get(PUBLIC + "/" + resort.getCode()))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.slopes[0].stale").value(true))
                .andExpect(jsonPath("$.slopes[1].stale").value(false));
    }

    @SafeVarargs
    private MockHttpServletRequestBuilder save(Map<String, Object>... changes) throws Exception {
        return put(ADMIN + "/" + resort.getCode())
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("changes", List.of(changes))));
    }

    private static Map<String, Object> change(String type, Long id, String day, String night) {
        return change(type, id, day, night, null);
    }

    private static Map<String, Object> change(
            String type, Long id, String day, String night, String reason) {
        Map<String, Object> change = new HashMap<>();
        change.put("facilityType", type);
        change.put("facilityId", id);
        change.put("dayStatus", day);
        change.put("nightStatus", night);
        change.put("reason", reason);
        return change;
    }

    private int count(String table) {
        Integer value =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM " + table + " WHERE resort_id IN (?, ?)",
                        Integer.class,
                        resort.getId(),
                        otherResort.getId());
        return value == null ? 0 : value;
    }

    private Resort resort() {
        String unique = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Resort saved =
                resorts.save(
                        Resort.builder()
                                .name("테스트리조트-" + unique)
                                .regionName("강원 테스트")
                                .code("T_OP_" + unique)
                                .displayOrder(900)
                                .active(true)
                                .country(ResortCountry.KR)
                                .routeLatitude(new BigDecimal("37.5000000"))
                                .routeLongitude(new BigDecimal("128.5000000"))
                                .build());
        resortIds.add(saved.getId());
        return saved;
    }

    private Slope slope(Resort owner, String name, int order) {
        return slopes.save(
                Slope.builder()
                        .resort(owner)
                        .name(name)
                        .difficulty(SlopeDifficulty.INTERMEDIATE)
                        .sourceUrl("https://example.com")
                        .checkedAt(LocalDate.of(2026, 12, 1))
                        .displayOrder(order)
                        .build());
    }

    private MockHttpSession login(Member member) throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        Map.of(
                                                                "email",
                                                                member.getEmail(),
                                                                "password",
                                                                PASSWORD))))
                        .andExpect(status().isOk())
                        .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private Member member(String prefix, Role role) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Member saved =
                members.save(
                        Member.builder()
                                .email(prefix + "-" + unique + "@snowthing.com")
                                .password(passwordEncoder.encode(PASSWORD))
                                .nickname(prefix + unique)
                                .role(role)
                                .status(MemberStatus.ACTIVE)
                                .build());
        memberIds.add(saved.getId());
        return saved;
    }
}
