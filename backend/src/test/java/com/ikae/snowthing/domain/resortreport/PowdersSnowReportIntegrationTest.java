package com.ikae.snowthing.domain.resortreport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
import com.ikae.snowthing.domain.slope.entity.Slope;
import com.ikae.snowthing.domain.slope.entity.SlopeDifficulty;
import com.ikae.snowthing.domain.slope.repository.SlopeRepository;

/**
 * 파우더스 연동 (IKA-234). 오늘의 설질 공개 조회, 파트너 서버의 연결 회원 대리 작성, 슬로프 조회의 별칭과 좌표를 실제 보안 설정으로 본다.
 *
 * <p>파트너 한도는 이 클래스에서만 켠다. 가명 ID는 테스트마다 새로 만들어 다른 테스트의 한도 창과 섞이지 않는다.
 */
@SpringBootTest(
        properties = {
            "snowthing.auth.partner.pairwise-secret=" + PowdersSnowReportIntegrationTest.PAIRWISE,
            "snowthing.auth.partner.clients.powders.name=파우더스",
            "snowthing.auth.partner.clients.powders.client-secret="
                    + PowdersSnowReportIntegrationTest.CLIENT_SECRET,
            "snowthing.auth.partner.clients.powders.redirect-uris=powders://link/callback",
            "snowthing.auth.partner.clients.other.client-secret="
                    + PowdersSnowReportIntegrationTest.OTHER_SECRET,
            "snowthing.auth.partner.clients.other.redirect-uris=other://callback",
            "snowthing.auth.partner.rate-limit-enabled=true"
        })
@AutoConfigureMockMvc
@Import(PowdersSnowReportIntegrationTest.FixedClockConfig.class)
class PowdersSnowReportIntegrationTest {

    static final String PAIRWISE = "test-pairwise-secret-0123456789-abcdefghijkl";
    static final String CLIENT_SECRET = "test-powders-client-secret-0123456789-abcdef";
    static final String OTHER_SECRET = "test-other-client-secret-0123456789-abcdefgh";
    private static final String WRITE = "/api/v1/partner/resort-reports";
    private static final String FULL_SCOPE = "nickname member_id resort_report";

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
    @Autowired private SlopeRepository slopes;
    @Autowired private PartnerConnectionRepository connections;

    private final List<Long> memberIds = new ArrayList<>();
    private final List<Long> resortIds = new ArrayList<>();
    private Resort resort;
    private Member member;
    private String subject;

    @BeforeEach
    void setUp() {
        resort = resort(ResortCountry.KR);
        member = member(MemberStatus.ACTIVE);
        subject = connect(member, "powders", FULL_SCOPE);
    }

    @AfterEach
    void tearDown() {
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM resort_report WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM partner_connection WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
        for (Long resortId : resortIds) {
            jdbc.update("DELETE FROM resort_report WHERE resort_id = ?", resortId);
            jdbc.update("DELETE FROM slope WHERE resort_id = ?", resortId);
            jdbc.update("DELETE FROM resort WHERE resort_id = ?", resortId);
        }
    }

    @Test
    @DisplayName("파트너가 연결 회원으로 쓴 제보는 그 닉네임으로 남고, 공개 조회에 요약과 함께 최신순으로 보인다")
    void partnerWriteThenPublicRead() throws Exception {
        write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), "  압설 상태 좋아요  ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reportId").isNumber())
                .andExpect(jsonPath("$.resortCode").value(resort.getCode()))
                .andExpect(jsonPath("$.authorNickname").value(member.getNickname()))
                .andExpect(jsonPath("$.content").value("압설 상태 좋아요"));
        write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), "오후엔 슬러시")
                .andExpect(status().isCreated());

        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM resort_report WHERE member_id = ?",
                                Long.class,
                                member.getId()))
                .isEqualTo(2L);

        mockMvc.perform(get(publicPath(resort.getCode())).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                .andExpect(header().string("Cache-Control", containsString("public")))
                .andExpect(jsonPath("$.resortCode").value(resort.getCode()))
                .andExpect(jsonPath("$.date").value("2026-12-06"))
                .andExpect(jsonPath("$.todayCount").value(2))
                .andExpect(jsonPath("$.latestReportedAt").value("2026-12-06T15:30:00+09:00"))
                .andExpect(jsonPath("$.reports.length()").value(1))
                .andExpect(jsonPath("$.reports[0].content").value("오후엔 슬러시"))
                .andExpect(jsonPath("$.reports[0].authorNickname").value(member.getNickname()))
                .andExpect(jsonPath("$.reports[0].canDelete").doesNotExist());
    }

    @Test
    @DisplayName("공개 조회: 제보가 없으면 0과 null, 해외 리조트와 없는 코드는 404, limit 범위 밖은 400")
    void publicReadEdges() throws Exception {
        mockMvc.perform(get(publicPath(resort.getCode())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.todayCount").value(0))
                .andExpect(jsonPath("$.latestReportedAt").doesNotExist())
                .andExpect(jsonPath("$.reports.length()").value(0));
        Resort japan = resort(ResortCountry.JP);
        mockMvc.perform(get(publicPath(japan.getCode()))).andExpect(status().isNotFound());
        mockMvc.perform(get(publicPath("NO_SUCH_RESORT"))).andExpect(status().isNotFound());
        mockMvc.perform(get(publicPath(resort.getCode())).param("limit", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(publicPath(resort.getCode())).param("limit", "21"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REPORT_007"));
    }

    @Test
    @DisplayName("클라이언트 인증: 헤더 없음, 틀린 비밀값, 다른 클라이언트 비밀값, 깨진 Basic은 모두 401이고 쓰지 않는다")
    void clientAuthentication() throws Exception {
        write(null, subject, resort.getCode(), "인증 없음").andExpect(status().isUnauthorized());
        write(basic("powders", CLIENT_SECRET + "x"), subject, resort.getCode(), "틀린 비밀값")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_031"));
        write(basic("powders", OTHER_SECRET), subject, resort.getCode(), "다른 비밀값")
                .andExpect(status().isUnauthorized());
        write("Basic !!!not-base64", subject, resort.getCode(), "깨진 헤더")
                .andExpect(status().isUnauthorized());
        write("Bearer " + CLIENT_SECRET, subject, resort.getCode(), "Bearer")
                .andExpect(status().isUnauthorized());
        assertNoReports();
    }

    @Test
    @DisplayName("Basic 스킴은 대소문자를 가리지 않고, 폼 인코딩한 ID와 비밀값도 받는다(RFC 6749 2.3.1)")
    void basicSchemeAndFormEncoding() throws Exception {
        String lower =
                "basic "
                        + Base64.getEncoder()
                                .encodeToString(
                                        ("powders:" + CLIENT_SECRET)
                                                .getBytes(StandardCharsets.UTF_8));
        write(lower, subject, resort.getCode(), "소문자 스킴").andExpect(status().isCreated());
        // 하이픈(-)을 %2D로 인코딩해 보낸 클라이언트도 같은 비밀값으로 본다.
        write(
                        basic("powders", CLIENT_SECRET.replace("-", "%2D")),
                        subject,
                        resort.getCode(),
                        "폼 인코딩")
                .andExpect(status().isCreated());
        write(basic("powders", "%zz"), subject, resort.getCode(), "깨진 인코딩")
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("회원 확인: 모르는 가명 ID, 다른 앱의 가명 ID, 끊긴 연결, 정지 회원은 403 AUTH_038이고 쓰지 않는다")
    void connectedMemberOnly() throws Exception {
        write(basic("powders", CLIENT_SECRET), "unknown-subject", resort.getCode(), "모름")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_038"));
        // 다른 앱(other)으로 연결한 회원의 가명 ID를 파우더스가 쓸 수 없다.
        Member otherMember = member(MemberStatus.ACTIVE);
        String otherSubject = connect(otherMember, "other", FULL_SCOPE);
        write(basic("powders", CLIENT_SECRET), otherSubject, resort.getCode(), "남의 앱")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_038"));
        // 연결을 끊으면 쓸 수 없다.
        jdbc.update(
                "UPDATE partner_connection SET revoked_at = NOW(6), revoke_reason = 'USER'"
                        + " WHERE member_id = ?",
                member.getId());
        write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), "끊김")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_038"));
        // 정지한 회원은 연결이 살아 있어도 쓸 수 없다.
        Member suspended = member(MemberStatus.SUSPENDED);
        String suspendedSubject = connect(suspended, "powders", FULL_SCOPE);
        write(basic("powders", CLIENT_SECRET), suspendedSubject, resort.getCode(), "정지")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_038"));
        assertNoReports();
    }

    @Test
    @DisplayName("설질 제보 동의 전에 연결한 회원은 403 AUTH_039로 다시 연결하라고 알린다")
    void oldScopeNeedsReconsent() throws Exception {
        Member old = member(MemberStatus.ACTIVE);
        String oldSubject = connect(old, "powders", "nickname member_id");
        write(basic("powders", CLIENT_SECRET), oldSubject, resort.getCode(), "옛 동의")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_039"));
        assertNoReports();
    }

    @Test
    @DisplayName("입력 검사: 빈 내용, 101자, 해외 리조트, 없는 리조트는 쓰지 않는다")
    void validation() throws Exception {
        write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), " ")
                .andExpect(status().isBadRequest());
        write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), "가".repeat(101))
                .andExpect(status().isBadRequest());
        Resort japan = resort(ResortCountry.JP);
        write(basic("powders", CLIENT_SECRET), subject, japan.getCode(), "해외")
                .andExpect(status().isNotFound());
        write(basic("powders", CLIENT_SECRET), subject, "NO_SUCH_RESORT", "없음")
                .andExpect(status().isNotFound());
        assertNoReports();
    }

    @Test
    @DisplayName("남용 방지: 회원 하루 5건을 넘기면 거절하고, 같은 회원 분당 6회를 넘기면 429다")
    void dailyAndPartnerLimits() throws Exception {
        for (int i = 1; i <= 5; i++) {
            write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), "제보 " + i)
                    .andExpect(status().isCreated());
        }
        write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), "여섯 번째")
                .andExpect(jsonPath("$.code").value("REPORT_003"));
        write(basic("powders", CLIENT_SECRET), subject, resort.getCode(), "일곱 번째")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_037"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM resort_report WHERE member_id = ?",
                                Long.class,
                                member.getId()))
                .isEqualTo(5L);
    }

    @Test
    @DisplayName("같은 Idempotency-Key로 다시 보내면 새로 쓰지 않고 처음 응답을 돌려준다")
    void idempotentRetry() throws Exception {
        String key = UUID.randomUUID().toString();
        String first =
                mockMvc.perform(
                                request(
                                                basic("powders", CLIENT_SECRET),
                                                subject,
                                                resort.getCode(),
                                                "재전송")
                                        .header("Idempotency-Key", key))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        String second =
                mockMvc.perform(
                                request(
                                                basic("powders", CLIENT_SECRET),
                                                subject,
                                                resort.getCode(),
                                                "재전송")
                                        .header("Idempotency-Key", key))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        assertThat(objectMapper.readTree(second).get("reportId"))
                .isEqualTo(objectMapper.readTree(first).get("reportId"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM resort_report WHERE member_id = ?",
                                Long.class,
                                member.getId()))
                .isEqualTo(1L);
    }

    @Test
    @DisplayName("슬로프 조회는 OSM 별칭과 대표 좌표를 준다. 값이 없으면 빈 목록과 null이다")
    void slopeAliasesAndCenter() throws Exception {
        slopes.save(
                Slope.builder()
                        .resort(resort)
                        .name("메가그린")
                        .difficulty(SlopeDifficulty.INTERMEDIATE)
                        .osmWayIds("533401532")
                        .centerLat(new BigDecimal("37.638831"))
                        .centerLon(new BigDecimal("128.675501"))
                        .osmAliases("Mega Green | 메가 그린")
                        .sourceUrl("https://example.com")
                        .checkedAt(LocalDate.of(2026, 12, 1))
                        .displayOrder(1)
                        .build());
        slopes.save(
                Slope.builder()
                        .resort(resort)
                        .name("레드")
                        .difficulty(SlopeDifficulty.ADVANCED)
                        .sourceUrl("https://example.com")
                        .checkedAt(LocalDate.of(2026, 12, 1))
                        .displayOrder(2)
                        .build());
        mockMvc.perform(get("/api/v1/slopes/resorts/" + resort.getCode()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slopes[0].name").value("메가그린"))
                .andExpect(jsonPath("$.slopes[0].osmWayIds[0]").value(533401532L))
                .andExpect(jsonPath("$.slopes[0].aliases[0]").value("Mega Green"))
                .andExpect(jsonPath("$.slopes[0].aliases[1]").value("메가 그린"))
                .andExpect(jsonPath("$.slopes[0].centerLat").value(37.638831))
                .andExpect(jsonPath("$.slopes[0].centerLon").value(128.675501))
                .andExpect(jsonPath("$.slopes[1].aliases.length()").value(0))
                .andExpect(jsonPath("$.slopes[1].centerLat").doesNotExist());
    }

    private ResultActions write(String authorization, String user, String code, String content)
            throws Exception {
        return mockMvc.perform(request(authorization, user, code, content));
    }

    private MockHttpServletRequestBuilder request(
            String authorization, String user, String code, String content) throws Exception {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("snowthingUserId", user);
        body.put("resortCode", code);
        body.put("content", content);
        // CSRF 토큰 없이 보낸다. 서버끼리 부르는 경로라 CSRF를 건너뛰어야 한다.
        MockHttpServletRequestBuilder builder =
                post(WRITE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body));
        if (authorization != null) {
            builder.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return builder;
    }

    private static String basic(String clientId, String secret) {
        return "Basic "
                + Base64.getEncoder()
                        .encodeToString((clientId + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }

    private static String publicPath(String code) {
        return "/api/v1/public/resorts/" + code + "/snow-reports";
    }

    private void assertNoReports() {
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM resort_report WHERE resort_id = ?",
                                Long.class,
                                resort.getId()))
                .isZero();
    }

    private String connect(Member owner, String clientId, String scope) {
        String value = "sub-" + UUID.randomUUID();
        connections.upsertConsent(
                owner.getId(), clientId, value, scope, LocalDateTime.of(2026, 12, 6, 10, 0));
        return value;
    }

    private Resort resort(ResortCountry country) {
        String unique = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Resort saved =
                resorts.save(
                        Resort.builder()
                                .name("파우더스연동-" + unique)
                                .regionName("강원 테스트")
                                .code("T_PW_" + unique)
                                .displayOrder(900)
                                .active(true)
                                .country(country)
                                .build());
        resortIds.add(saved.getId());
        return saved;
    }

    private Member member(MemberStatus status) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Member saved =
                members.save(
                        Member.builder()
                                .email("pw-" + unique + "@snowthing.com")
                                .password("unused")
                                .nickname("pw" + unique)
                                .role(Role.ROLE_USER)
                                .status(status)
                                .build());
        memberIds.add(saved.getId());
        return saved;
    }
}
