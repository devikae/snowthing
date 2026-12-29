package com.ikae.snowthing.domain.resortreport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.partner.repository.PartnerConnectionRepository;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.entity.ResortCountry;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.moderation.entity.ModerationStatus;
import com.ikae.snowthing.domain.moderation.entity.ModerationTargetType;
import com.ikae.snowthing.domain.moderation.repository.ContentModerationRepository;
import com.ikae.snowthing.domain.resortreport.dto.ResortReportCreateRequest;
import com.ikae.snowthing.domain.resortreport.entity.ResortReportSource;
import com.ikae.snowthing.domain.resortreport.service.ResortReportService;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 파우더스에서 눈팅 계정을 연결하지 않은 사용자의 설질 제보 (IKA-234 후속). 회원 없이 "파우더스 사용자"로 남고, 키별 한도와 관리자 처리가 회원 제보처럼 되는지
 * 실제 보안 설정으로 본다.
 */
@SpringBootTest(
        properties = {
            "snowthing.auth.partner.pairwise-secret="
                    + PowdersGuestSnowReportIntegrationTest.PAIRWISE,
            "snowthing.auth.partner.clients.powders.name=파우더스",
            "snowthing.auth.partner.clients.powders.client-secret="
                    + PowdersGuestSnowReportIntegrationTest.CLIENT_SECRET,
            "snowthing.auth.partner.clients.powders.redirect-uris=powders://link/callback",
            "snowthing.auth.partner.clients.other.client-secret="
                    + PowdersGuestSnowReportIntegrationTest.OTHER_SECRET,
            "snowthing.auth.partner.clients.other.redirect-uris=other://callback",
            "snowthing.auth.partner.rate-limit-enabled=true"
        })
@AutoConfigureMockMvc
@Import(PowdersGuestSnowReportIntegrationTest.FixedClockConfig.class)
class PowdersGuestSnowReportIntegrationTest {

    static final String PAIRWISE = "test-pairwise-secret-0123456789-abcdefghijkl";
    static final String CLIENT_SECRET = "test-powders-client-secret-0123456789-abcdef";
    static final String OTHER_SECRET = "test-other-client-secret-0123456789-abcdefgh";
    private static final String WRITE = "/api/v1/partner/resort-reports";
    private static final String GUEST_NAME = "파우더스 사용자";

    /** 2026-12-06 15:30 KST. 설질 제보 시즌 안이다. */
    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-06T06:30:00Z"), ZoneId.of("Asia/Seoul"));
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MemberRepository members;
    @Autowired private ResortRepository resorts;
    @Autowired private PartnerConnectionRepository connections;
    @Autowired private ResortReportService service;
    @Autowired private ContentModerationRepository moderationRows;

    private final List<Long> memberIds = new ArrayList<>();
    private final List<Long> resortIds = new ArrayList<>();
    private Resort resort;
    private String guestKey;

    @BeforeEach
    void setUp() {
        resort = resort(ResortCountry.KR);
        guestKey = newKey();
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM resort_report_guest_quota WHERE partner_user_key = ?", guestKey);
        for (Long resortId : resortIds) {
            jdbc.update(
                    "DELETE FROM resort_report_guest_quota WHERE partner_user_key IN (SELECT"
                            + " partner_user_key FROM resort_report WHERE resort_id = ?)",
                    resortId);
            jdbc.update(
                    "DELETE FROM content_moderation WHERE target_type = 'RESORT_REPORT' AND"
                            + " target_id IN (SELECT report_id FROM resort_report WHERE resort_id = ?)",
                    resortId);
            jdbc.update("DELETE FROM resort_report WHERE resort_id = ?", resortId);
            jdbc.update("DELETE FROM resort WHERE resort_id = ?", resortId);
        }
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM admin_action_log WHERE actor_member_id = ?", memberId);
            jdbc.update("DELETE FROM partner_connection WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
    }

    @Test
    @DisplayName("미연결 사용자 제보는 회원 없이 파우더스 사용자와 POWDERS 출처로 남고, 공개 조회와 웹 목록에 같은 이름으로 보인다")
    void guestWriteShowsAsPowdersUser() throws Exception {
        write(guest(guestKey, resort.getCode(), "압설, 오전 상태 좋아요"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorNickname").value(GUEST_NAME))
                .andExpect(jsonPath("$.source").value("POWDERS"))
                .andExpect(jsonPath("$.canDelete").value(false))
                .andExpect(jsonPath("$.content").value("압설, 오전 상태 좋아요"));

        Map<String, Object> row =
                jdbc.queryForMap(
                        "SELECT member_id, source, partner_user_key FROM resort_report"
                                + " WHERE resort_id = ?",
                        resort.getId());
        assertThat(row.get("member_id")).isNull();
        assertThat(row.get("source")).isEqualTo("POWDERS");
        assertThat(row.get("partner_user_key")).isEqualTo(guestKey);

        mockMvc.perform(get("/api/v1/public/resorts/" + resort.getCode() + "/snow-reports"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.todayCount").value(1))
                .andExpect(jsonPath("$.reports[0].authorNickname").value(GUEST_NAME))
                .andExpect(jsonPath("$.reports[0].source").value("POWDERS"));
        mockMvc.perform(get("/api/v1/resort-reports/today").param("resortId", "" + resort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].authorNickname").value(GUEST_NAME))
                .andExpect(jsonPath("$.content[0].canDelete").value(false));
    }

    @Test
    @DisplayName("연결 회원 제보는 그대로 회원 닉네임과 SNOWTHING 출처다")
    void connectedMemberPathUnchanged() throws Exception {
        Member member = member(Role.ROLE_USER);
        String subject = "sub-" + UUID.randomUUID();
        connections.upsertConsent(
                member.getId(),
                "powders",
                subject,
                "nickname member_id resort_report",
                LocalDateTime.of(2026, 12, 6, 10, 0));
        Map<String, String> body = new LinkedHashMap<>();
        body.put("snowthingUserId", subject);
        body.put("resortCode", resort.getCode());
        body.put("content", "연결 회원");
        write(request(basic("powders", CLIENT_SECRET), body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorNickname").value(member.getNickname()))
                .andExpect(jsonPath("$.source").value("SNOWTHING"));
    }

    @Test
    @DisplayName(
            "작성자 규칙: 둘 다, 둘 다 없음은 400 AUTH_040, 키 형식이 틀리면 400, 다른 앱의 미연결 제보는 403 AUTH_041, 인증 없으면 401")
    void authorRules() throws Exception {
        Map<String, String> both = guest(guestKey, resort.getCode(), "둘 다");
        both.put("snowthingUserId", "sub-x");
        write(request(basic("powders", CLIENT_SECRET), both))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_040"));
        Map<String, String> none = guest(null, resort.getCode(), "없음");
        none.remove("partnerUserKey");
        write(request(basic("powders", CLIENT_SECRET), none))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_040"));
        write(guest("short", resort.getCode(), "짧은 키")).andExpect(status().isBadRequest());
        write(guest("a".repeat(31) + "!", resort.getCode(), "글자"))
                .andExpect(status().isBadRequest());
        write(request(basic("other", OTHER_SECRET), guest(guestKey, resort.getCode(), "다른 앱")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_041"));
        write(request(null, guest(guestKey, resort.getCode(), "인증 없음")))
                .andExpect(status().isUnauthorized());
        write(guest(guestKey, resort(ResortCountry.JP).getCode(), "해외"))
                .andExpect(status().isNotFound());
        assertThat(count()).isZero();
    }

    @Test
    @DisplayName("한도: 키마다 하루 5건, 6번째부터 REPORT_003, 분당 6회를 넘으면 429. 다른 키는 따로 센다")
    void limitsPerKey() throws Exception {
        for (int i = 1; i <= 5; i++) {
            write(guest(guestKey, resort.getCode(), "제보 " + i)).andExpect(status().isCreated());
        }
        write(guest(guestKey, resort.getCode(), "여섯 번째"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("REPORT_003"));
        write(guest(guestKey, resort.getCode(), "일곱 번째"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_037"));
        write(guest(newKey(), resort.getCode(), "다른 사용자")).andExpect(status().isCreated());
        assertThat(count()).isEqualTo(6L);
    }

    @Test
    @DisplayName("같은 Idempotency-Key 재전송은 한 건만 남고, 다른 사용자 키의 같은 Idempotency-Key는 따로 쓴다")
    void idempotency() throws Exception {
        String idem = UUID.randomUUID().toString();
        String first = body(write(guest(guestKey, resort.getCode(), "재전송"), idem));
        String second = body(write(guest(guestKey, resort.getCode(), "재전송"), idem));
        assertThat(objectMapper.readTree(second).get("reportId"))
                .isEqualTo(objectMapper.readTree(first).get("reportId"));
        write(guest(newKey(), resort.getCode(), "재전송"), idem).andExpect(status().isCreated());
        assertThat(count()).isEqualTo(2L);
    }

    @Test
    @DisplayName("관리자는 목록에서 파우더스 사용자로 보고 숨기고 지울 수 있다. 일반 회원은 지울 수 없다")
    void adminModeration() throws Exception {
        long reportId =
                objectMapper
                        .readTree(body(write(guest(guestKey, resort.getCode(), "관리 대상"))))
                        .get("reportId")
                        .asLong();
        CustomUserDetails admin = new CustomUserDetails(member(Role.ROLE_ADMIN));
        CustomUserDetails rider = new CustomUserDetails(member(Role.ROLE_USER));

        mockMvc.perform(get("/api/v1/admin/resort-reports").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.items[?(@.reportId == " + reportId + ")].writerNickname")
                                .value(GUEST_NAME));

        mockMvc.perform(
                        patch("/api/v1/admin/resort-reports/{id}/moderation-status", reportId)
                                .with(user(admin))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"moderationStatus\":\"HIDDEN\"}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/public/resorts/" + resort.getCode() + "/snow-reports"))
                .andExpect(jsonPath("$.todayCount").value(0));

        mockMvc.perform(
                        delete("/api/v1/resort-reports/{id}", reportId)
                                .with(user(rider))
                                .with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(
                        delete("/api/v1/resort-reports/{id}", reportId)
                                .with(user(admin))
                                .with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM resort_report WHERE report_id = ?",
                                String.class,
                                reportId))
                .isEqualTo("DELETED");
    }

    @Test
    @DisplayName("키는 대소문자를 구분한다. 대소문자만 다른 키는 다른 사용자로 따로 센다")
    void keysAreCaseSensitive() throws Exception {
        String upper = "A".repeat(64);
        String mixed = "a" + "A".repeat(63);
        for (int i = 1; i <= 5; i++) {
            write(guest(upper, resort.getCode(), "대문자 " + i)).andExpect(status().isCreated());
        }
        write(guest(mixed, resort.getCode(), "다른 키")).andExpect(status().isCreated());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM resort_report WHERE partner_user_key = ?",
                                Long.class,
                                mixed))
                .isEqualTo(1L);
        jdbc.update(
                "DELETE FROM resort_report_guest_quota WHERE partner_user_key IN (?, ?)",
                upper,
                mixed);
    }

    @Test
    @DisplayName("같은 키로 동시에 10번 써도 하루 5건까지만 남는다")
    void dailyLimitHoldsUnderConcurrency() throws Exception {
        ResortReportCreateRequest create =
                ResortReportCreateRequest.builder()
                        .resortId(resort.getId())
                        .content("동시 제보")
                        .build();
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                try {
                                    service.createPartnerGuestReport(
                                            ResortReportSource.POWDERS, guestKey, create);
                                    return true;
                                } catch (CustomException e) {
                                    return false;
                                }
                            }));
        }
        start.countDown();
        int created = 0;
        for (Future<Boolean> result : results) {
            created += result.get(30, TimeUnit.SECONDS) ? 1 : 0;
        }
        pool.shutdown();
        assertThat(created).isEqualTo(5);
        assertThat(count()).isEqualTo(5L);
    }

    @Test
    @DisplayName("자동 검수는 회원이 없는 제보도 출처와 키로 묶어 같은 사용자의 같은 내용을 중복으로 센다")
    void moderationGroupsByPartnerKey() throws Exception {
        write(guest(guestKey, resort.getCode(), "똑같은 내용")).andExpect(status().isCreated());
        long second =
                objectMapper
                        .readTree(body(write(guest(guestKey, resort.getCode(), "똑같은 내용"))))
                        .get("reportId")
                        .asLong();
        write(guest(newKey(), resort.getCode(), "똑같은 내용")).andExpect(status().isCreated());

        Long moderationId =
                jdbc.queryForObject(
                        "SELECT content_moderation_id FROM content_moderation"
                                + " WHERE target_type = 'RESORT_REPORT' AND target_id = ?",
                        Long.class,
                        second);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT partner_author_key FROM content_moderation"
                                        + " WHERE content_moderation_id = ?",
                                String.class,
                                moderationId))
                .isEqualTo("POWDERS:" + guestKey);
        Map<String, Object> stored =
                jdbc.queryForMap(
                        "SELECT content_hash, created_at FROM content_moderation"
                                + " WHERE content_moderation_id = ?",
                        moderationId);
        LocalDateTime createdAt = (LocalDateTime) stored.get("created_at");
        ContentModerationRepository.Row row =
                new ContentModerationRepository.Row(
                        moderationId,
                        ModerationTargetType.RESORT_REPORT,
                        second,
                        null,
                        null,
                        "POWDERS:" + guestKey,
                        (String) stored.get("content_hash"),
                        ModerationStatus.PENDING,
                        null,
                        null,
                        null,
                        0,
                        createdAt,
                        null,
                        null);
        // 같은 키의 첫 제보만 센다. 다른 키(다른 사용자)의 같은 내용은 세지 않는다.
        assertThat(moderationRows.countDuplicateTargets(row, createdAt.minusMinutes(10)))
                .isEqualTo(1);
    }

    private ResultActions write(Map<String, String> body) throws Exception {
        return write(body, null);
    }

    private ResultActions write(Map<String, String> body, String idempotencyKey) throws Exception {
        MockHttpServletRequestBuilder builder = request(basic("powders", CLIENT_SECRET), body);
        if (idempotencyKey != null) {
            builder.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(builder);
    }

    private ResultActions write(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(builder);
    }

    private MockHttpServletRequestBuilder request(String authorization, Map<String, String> body)
            throws Exception {
        MockHttpServletRequestBuilder builder =
                post(WRITE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body));
        if (authorization != null) {
            builder.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return builder;
    }

    private static Map<String, String> guest(String key, String code, String content) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("partnerUserKey", key);
        body.put("resortCode", code);
        body.put("content", content);
        return body;
    }

    private static String body(ResultActions result) throws Exception {
        return result.andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    /** 파우더스 사용자 ID의 SHA-256 16진수처럼 보이는 64자 키. */
    private static String newKey() {
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }

    private static String basic(String clientId, String secret) {
        return "Basic "
                + Base64.getEncoder()
                        .encodeToString((clientId + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }

    private long count() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM resort_report WHERE resort_id = ?",
                Long.class,
                resort.getId());
    }

    private Resort resort(ResortCountry country) {
        String unique = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Resort saved =
                resorts.save(
                        Resort.builder()
                                .name("파우더스미연결-" + unique)
                                .regionName("강원 테스트")
                                .code("T_PG_" + unique)
                                .displayOrder(900)
                                .active(true)
                                .country(country)
                                .build());
        resortIds.add(saved.getId());
        return saved;
    }

    private Member member(Role role) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Member saved =
                members.save(
                        Member.builder()
                                .email("pg-" + unique + "@snowthing.com")
                                .password("unused")
                                .nickname("pg" + unique)
                                .role(role)
                                .status(MemberStatus.ACTIVE)
                                .build());
        memberIds.add(saved.getId());
        return saved;
    }
}
