package com.ikae.snowthing.domain.auth.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.dto.MemberLoginRequest;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberResortRepository;
import com.ikae.snowthing.domain.member.repository.MemberRidingStyleRepository;
import com.ikae.snowthing.domain.member.service.MemberService;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.token.AccessTokenClaims;
import com.ikae.snowthing.global.security.token.AccessTokenService;

/**
 * 앱 로그인 API(IKA-148). 실제 Redis를 쓴다. 로컬은 docker compose --profile redis up -d, CI는 워크플로의 redis 서비스다.
 *
 * <p>소셜 콜백은 컨트롤러 단위 테스트가 본다. 여기서는 콜백이 만든 것과 같은 코드를 저장소로 직접 만들고, 앱처럼 CSRF 토큰 없이 부른다.
 */
@SpringBootTest(properties = "snowthing.auth.token.enabled=true")
@AutoConfigureMockMvc
class AppAuthIntegrationTest {

    private static final String EMAIL = "app-login@snowthing.com";
    private static final String VERIFIER = "app-login-code-verifier-0123456789-abcdefghijk";
    private static final String CHALLENGE = Pkce.s256(VERIFIER);
    private static final String APP_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Mobile/15E148 SnowThingApp/1.0.0";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberResortRepository memberResortRepository;
    @Autowired private MemberRidingStyleRepository memberRidingStyleRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private AppLoginCodeStore codeStore;
    @Autowired private AccessTokenService accessTokenService;

    private Member member;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(EMAIL)
                        .password("Password123!")
                        .nickname("앱보더")
                        .build());
        member = memberRepository.findByEmail(EMAIL).orElseThrow();
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    private void cleanUp() {
        jdbc.update("DELETE FROM persistent_logins");
        memberResortRepository.deleteAll();
        memberRidingStyleRepository.deleteAll();
        memberRepository.deleteAll();
        for (String pattern : new String[] {"auth:rt:*", AppLoginCodeStore.KEY_PREFIX + "*"}) {
            Set<String> keys = redis.keys(pattern);
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        }
    }

    private String exchangeCode() {
        return codeStore.issue(member.getPublicId(), Instant.now(), CHALLENGE);
    }

    private ResultActions postJson(String path, Map<String, ?> body) throws Exception {
        return mockMvc.perform(
                post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)));
    }

    private JsonNode exchange(String code) throws Exception {
        MvcResult result =
                postJson(
                                "/api/v1/auth/app/exchange",
                                Map.of("code", code, "codeVerifier", VERIFIER))
                        .andExpect(status().isOk())
                        .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("교환 코드는 CSRF 없이 액세스, 리프레시 토큰으로 바뀌고 쿠키는 만들지 않는다")
    void exchange_IssuesTokensInBody() throws Exception {
        MvcResult result =
                postJson(
                                "/api/v1/auth/app/exchange",
                                Map.of("code", exchangeCode(), "codeVerifier", VERIFIER))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andExpect(jsonPath("$.accessTokenExpiresIn").value(900))
                        .andExpect(jsonPath("$.refreshTokenExpiresIn").value(2592000))
                        .andReturn();

        assertThat(result.getResponse().getCookies()).isEmpty();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        AccessTokenClaims claims =
                accessTokenService.verify(body.get("accessToken").asText()).orElseThrow();
        assertThat(claims.publicId()).isEqualTo(member.getPublicId());
        String family = body.get("refreshToken").asText().split("\\.")[0];
        assertThat(claims.sessionId()).isEqualTo(family);
        assertThat(redis.hasKey("auth:rt:fam:" + family)).isTrue();
    }

    @Test
    @DisplayName("같은 코드를 두 번 쓰면 두 번째는 거부한다")
    void exchange_ReusedCode_Rejected() throws Exception {
        String code = exchangeCode();
        exchange(code);

        postJson("/api/v1/auth/app/exchange", Map.of("code", code, "codeVerifier", VERIFIER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_024"));
    }

    @Test
    @DisplayName("만료된 코드는 거부한다")
    void exchange_ExpiredCode_Rejected() throws Exception {
        String code = exchangeCode();
        redis.delete(AppLoginCodeStore.KEY_PREFIX + code);

        postJson("/api/v1/auth/app/exchange", Map.of("code", code, "codeVerifier", VERIFIER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_024"));
    }

    @Test
    @DisplayName("코드는 짧은 TTL로 저장된다")
    void exchangeCode_HasShortTtl() {
        String code = exchangeCode();

        assertThat(redis.getExpire(AppLoginCodeStore.KEY_PREFIX + code)).isBetween(55L, 60L);
    }

    @Test
    @DisplayName("정지된 회원은 코드가 있어도 토큰을 받지 못한다")
    void exchange_SuspendedMember_Rejected() throws Exception {
        String code = exchangeCode();
        jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE member_id = ?", member.getId());

        postJson("/api/v1/auth/app/exchange", Map.of("code", code, "codeVerifier", VERIFIER))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("리프레시를 회전하면 새 토큰이 나오고 옛 리프레시를 다시 쓰면 모두 끊는다")
    void refresh_RotatesAndDetectsReuse() throws Exception {
        JsonNode tokens = exchange(exchangeCode());
        String oldRefresh = tokens.get("refreshToken").asText();

        MvcResult result =
                postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", oldRefresh))
                        .andExpect(status().isOk())
                        .andReturn();
        JsonNode rotated = objectMapper.readTree(result.getResponse().getContentAsString());
        String newRefresh = rotated.get("refreshToken").asText();
        assertThat(newRefresh).isNotEqualTo(oldRefresh);
        assertThat(accessTokenService.verify(rotated.get("accessToken").asText())).isPresent();

        // 유예 60초를 지난 것처럼 회전 시각을 옮긴 뒤 옛 값을 다시 쓴다.
        String family = oldRefresh.split("\\.")[0];
        redis.opsForHash().put("auth:rt:fam:" + family, "rotated_at", "0");
        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", oldRefresh))
                .andExpect(status().isUnauthorized());
        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", newRefresh))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("앱 로그아웃은 이 기기의 리프레시를 지운다")
    void logout_DeletesFamily() throws Exception {
        JsonNode tokens = exchange(exchangeCode());

        postJson(
                        "/api/v1/auth/app/logout",
                        Map.of("accessToken", tokens.get("accessToken").asText()))
                .andExpect(status().isNoContent());

        postJson(
                        "/api/v1/auth/app/refresh",
                        Map.of("refreshToken", tokens.get("refreshToken").asText()))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions webSession(String authorization) throws Exception {
        var request = post("/api/v1/auth/app/web-session").header(HttpHeaders.USER_AGENT, APP_UA);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return mockMvc.perform(request);
    }

    @Test
    @DisplayName("웹뷰가 앱 액세스 토큰(Bearer)으로 부르면 웹 로그인과 같은 쿠키가 생기고 로그인 시각은 앱 로그인을 잇는다")
    void webSession_IssuesWebCookies() throws Exception {
        JsonNode tokens = exchange(exchangeCode());
        String appAccess = tokens.get("accessToken").asText();

        MvcResult result =
                webSession("Bearer " + appAccess)
                        .andExpect(status().isNoContent())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andReturn();

        Cookie access = result.getResponse().getCookie("SNOWTHING_ACCESS");
        Cookie refresh = result.getResponse().getCookie("SNOWTHING_REFRESH");
        assertThat(access).isNotNull();
        assertThat(access.isHttpOnly()).isTrue();
        assertThat(access.getPath()).isEqualTo("/");
        assertThat(refresh).isNotNull();
        assertThat(refresh.getPath()).isEqualTo("/api/v1/auth/refresh");
        AccessTokenClaims webClaims = accessTokenService.verify(access.getValue()).orElseThrow();
        AccessTokenClaims appClaims = accessTokenService.verify(appAccess).orElseThrow();
        // 웹뷰는 자기 로그인 묶음을 따로 갖는다. 웹 로그아웃이 앱 토큰을 끊지 않는다.
        assertThat(webClaims.sessionId()).isNotEqualTo(appClaims.sessionId());
        assertThat(webClaims.authTime()).isEqualTo(appClaims.authTime());

        // 받은 쿠키로 회원 API를 부를 수 있다.
        mockMvc.perform(get("/api/v1/members/me/settings").cookie(access))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Bearer가 없거나 틀린 토큰이면 쿠키를 만들지 않는다")
    void webSession_MissingOrInvalidToken_Rejected() throws Exception {
        MvcResult missing = webSession(null).andExpect(status().isUnauthorized()).andReturn();
        assertThat(missing.getResponse().getCookie("SNOWTHING_ACCESS")).isNull();

        webSession("Bearer not-a-token").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("만료된 앱 액세스 토큰은 TOKEN_EXPIRED라 앱이 재발급 뒤 다시 부른다")
    void webSession_ExpiredToken_TokenExpired() throws Exception {
        Instant past = Instant.now().minus(Duration.ofHours(1));
        String expired =
                ReflectionTestUtils.invokeMethod(
                        accessTokenService,
                        "issueAt",
                        member.getPublicId(),
                        member.getId(),
                        "family-x",
                        past,
                        past);
        webSession("Bearer " + expired)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_022"));
    }

    @Test
    @DisplayName("정지된 회원의 앱 토큰으로는 웹뷰 쿠키를 만들지 않는다")
    void webSession_SuspendedMember_Rejected() throws Exception {
        String appAccess = exchange(exchangeCode()).get("accessToken").asText();
        jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE member_id = ?", member.getId());

        webSession("Bearer " + appAccess).andExpect(status().isUnauthorized());
    }

    private MvcResult emailLogin() throws Exception {
        return mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                MemberLoginRequest.builder()
                                                        .email(EMAIL)
                                                        .password("Password123!")
                                                        .build())))
                .andExpect(status().isOk())
                .andReturn();
    }

    @Test
    @DisplayName("웹뷰에서 이메일로 로그인한 회원은 교환 코드를 받아 앱 토큰으로 바꾼다")
    void code_EmailLoginInWebView_ExchangesForAppTokens() throws Exception {
        Cookie access = emailLogin().getResponse().getCookie("SNOWTHING_ACCESS");

        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/app/code")
                                        .header(HttpHeaders.USER_AGENT, APP_UA)
                                        .with(csrf())
                                        .cookie(access)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        Map.of("codeChallenge", CHALLENGE))))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andReturn();
        String code =
                objectMapper
                        .readTree(result.getResponse().getContentAsString())
                        .get("code")
                        .asText();

        JsonNode tokens = exchange(code);
        AccessTokenClaims appClaims =
                accessTokenService.verify(tokens.get("accessToken").asText()).orElseThrow();
        AccessTokenClaims webClaims = accessTokenService.verify(access.getValue()).orElseThrow();
        assertThat(appClaims.publicId()).isEqualTo(member.getPublicId());
        // 앱은 웹과 다른 로그인 묶음을 갖고, 로그인 시각은 웹 로그인을 잇는다.
        assertThat(appClaims.sessionId()).isNotEqualTo(webClaims.sessionId());
        assertThat(appClaims.authTime()).isEqualTo(webClaims.authTime());
    }

    @Test
    @DisplayName("교환 코드 발급은 CSRF 토큰이 없으면 거부한다")
    void code_WithoutCsrf_Forbidden() throws Exception {
        Cookie access = emailLogin().getResponse().getCookie("SNOWTHING_ACCESS");

        mockMvc.perform(
                        post("/api/v1/auth/app/code")
                                .header(HttpHeaders.USER_AGENT, APP_UA)
                                .cookie(access))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("로그인하지 않으면 교환 코드를 받지 못한다")
    void code_Anonymous_Unauthorized() throws Exception {
        mockMvc.perform(
                        post("/api/v1/auth/app/code")
                                .header(HttpHeaders.USER_AGENT, APP_UA)
                                .with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("토큰 auth_time 없이 인증된 요청은 로그인 묶음을 확인할 수 없어 교환 코드를 받지 못한다")
    void code_AuthenticatedWithoutToken_Unauthorized() throws Exception {
        mockMvc.perform(
                        post("/api/v1/auth/app/code")
                                .header(HttpHeaders.USER_AGENT, APP_UA)
                                .with(user(new CustomUserDetails(member)))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                Map.of("codeChallenge", CHALLENGE))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_020"));
    }

    @Test
    @DisplayName("code_verifier가 없거나 틀리면 400이고 그 코드는 버려진다")
    void exchange_PkceMismatch_RejectedAndCodeBurned() throws Exception {
        String code = exchangeCode();

        postJson("/api/v1/auth/app/exchange", Map.of("code", code))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_028"));
        postJson("/api/v1/auth/app/exchange", Map.of("code", code, "codeVerifier", VERIFIER))
                .andExpect(status().isUnauthorized());

        String other = exchangeCode();
        postJson(
                        "/api/v1/auth/app/exchange",
                        Map.of("code", other, "codeVerifier", VERIFIER.replace('a', 'b')))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_028"));
    }

    @Test
    @DisplayName("이메일 로그인 회원도 codeChallenge 없이는 코드를 받지 못한다")
    void code_WithoutChallenge_BadRequest() throws Exception {
        Cookie access = emailLogin().getResponse().getCookie("SNOWTHING_ACCESS");

        mockMvc.perform(
                        post("/api/v1/auth/app/code")
                                .header(HttpHeaders.USER_AGENT, APP_UA)
                                .with(csrf())
                                .cookie(access))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_029"));
    }

    @Test
    @DisplayName("회전 응답을 잃고 60초 안에 같은 값으로 다시 재발급하면 새 리프레시를 받고 로그인이 이어진다")
    void refresh_RetryAfterLostResponse_Reissues() throws Exception {
        String s0 = exchange(exchangeCode()).get("refreshToken").asText();
        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", s0))
                .andExpect(status().isOk()); // 이 응답을 잃었다고 본다

        MvcResult retry =
                postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", s0))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                        .andReturn();
        String s2 =
                objectMapper
                        .readTree(retry.getResponse().getContentAsString())
                        .get("refreshToken")
                        .asText();

        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", s2)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("앱 로그아웃 뒤 남은 액세스 토큰으로는 웹뷰 쿠키를 만들지 못한다")
    void webSession_AfterLogout_Rejected() throws Exception {
        String access = exchange(exchangeCode()).get("accessToken").asText();
        postJson("/api/v1/auth/app/logout", Map.of("accessToken", access))
                .andExpect(status().isNoContent());

        webSession("Bearer " + access).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("웹에서 로그아웃한 액세스 쿠키로는 앱 교환 코드를 받지 못한다")
    void code_AfterWebLogout_Rejected() throws Exception {
        Cookie access = emailLogin().getResponse().getCookie("SNOWTHING_ACCESS");
        mockMvc.perform(post("/api/v1/auth/logout").with(csrf()).cookie(access));

        mockMvc.perform(
                        post("/api/v1/auth/app/code")
                                .header(HttpHeaders.USER_AGENT, APP_UA)
                                .with(csrf())
                                .cookie(access)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                Map.of("codeChallenge", CHALLENGE))))
                .andExpect(status().isUnauthorized());
    }

    private String refreshOk(String token) throws Exception {
        MvcResult result =
                postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", token))
                        .andExpect(status().isOk())
                        .andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .get("refreshToken")
                .asText();
    }

    @Test
    @DisplayName("재시도 뒤 늦게 도착한 첫 회전 값(s1)으로도 이어서 재발급할 수 있다")
    void refresh_DelayedFirstResponse_StillUsable() throws Exception {
        String s0 = exchange(exchangeCode()).get("refreshToken").asText();
        String s1 = refreshOk(s0); // 늦게 도착
        refreshOk(s0); // 재시도로 s2를 받았지만 앱은 늦게 온 s1을 저장했다

        refreshOk(s1);
    }

    @Test
    @DisplayName("재시도해도 유예 60초는 처음 회전 시각에서 늘어나지 않는다")
    void refresh_RetriesDoNotExtendGrace() throws Exception {
        String s0 = exchange(exchangeCode()).get("refreshToken").asText();
        refreshOk(s0);
        refreshOk(s0);
        String family = s0.split("\\.")[0];
        String rotatedAt = (String) redis.opsForHash().get("auth:rt:fam:" + family, "rotated_at");
        redis.opsForHash()
                .put(
                        "auth:rt:fam:" + family,
                        "rotated_at",
                        Long.toString(Long.parseLong(rotatedAt) - 61_000));

        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", s0))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("다른 회원의 로그인 묶음 id를 가진 토큰으로는 웹뷰 쿠키를 만들지 못한다")
    void webSession_FamilyOfAnotherMember_Rejected() throws Exception {
        String otherFamily = exchange(exchangeCode()).get("refreshToken").asText().split("\\.")[0];
        redis.opsForHash().put("auth:rt:fam:" + otherFamily, "member", "someone-else");
        String access =
                accessTokenService.issue(
                        member.getPublicId(), member.getId(), otherFamily, Instant.now());

        webSession("Bearer " + access).andExpect(status().isUnauthorized());
    }

    // ===== 보안 검수 반영(#253 리뷰) =====

    private Cookie webviewRefresh(String appAccess) throws Exception {
        return webSession("Bearer " + appAccess)
                .andExpect(status().isNoContent())
                .andReturn()
                .getResponse()
                .getCookie("SNOWTHING_REFRESH");
    }

    private ResultActions webRefresh(Cookie refresh) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").with(csrf()).cookie(refresh));
    }

    private ResultActions appMe(String authorization) throws Exception {
        var request = get("/api/v1/auth/app/me");
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return mockMvc.perform(request);
    }

    @Test
    @DisplayName("앱 액세스 토큰(Bearer)으로 내 닉네임과 프로필 사진만 받는다")
    void appMe_ReturnsNicknameAndProfileImage() throws Exception {
        jdbc.update(
                "UPDATE member SET profile_image_url = ? WHERE member_id = ?",
                "https://cdn.example.com/p.png",
                member.getId());
        String appAccess = exchange(exchangeCode()).get("accessToken").asText();

        appMe("Bearer " + appAccess)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.nickname").value("앱보더"))
                .andExpect(jsonPath("$.profileImageUrl").value("https://cdn.example.com/p.png"))
                .andExpect(jsonPath("$.email").doesNotExist());
    }

    @Test
    @DisplayName("앱 프로필은 토큰이 없거나 틀리거나, 웹 쿠키 토큰이거나, 로그아웃 뒤면 401이다")
    void appMe_InvalidTokens_Rejected() throws Exception {
        appMe(null).andExpect(status().isUnauthorized());
        appMe("Bearer not-a-token").andExpect(status().isUnauthorized());

        Cookie webAccess = emailLogin().getResponse().getCookie("SNOWTHING_ACCESS");
        appMe("Bearer " + webAccess.getValue()).andExpect(status().isUnauthorized());

        String appAccess = exchange(exchangeCode()).get("accessToken").asText();
        postJson("/api/v1/auth/app/logout", Map.of("accessToken", appAccess))
                .andExpect(status().isNoContent());
        appMe("Bearer " + appAccess).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("만료된 앱 토큰으로 프로필을 부르면 TOKEN_EXPIRED라 앱이 재발급 뒤 다시 부른다")
    void appMe_ExpiredToken_TokenExpired() throws Exception {
        Instant past = Instant.now().minus(Duration.ofHours(1));
        String expired =
                ReflectionTestUtils.invokeMethod(
                        accessTokenService,
                        "issueAt",
                        member.getPublicId(),
                        member.getId(),
                        "family-x",
                        past,
                        past);
        appMe("Bearer " + expired)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_022"));
    }

    @Test
    @DisplayName("웹 쿠키로 받은 액세스 토큰으로는 웹뷰 로그인을 만들 수 없다(앱 family만 받는다)")
    void webSession_WebIssuedToken_Rejected() throws Exception {
        Cookie webAccess = emailLogin().getResponse().getCookie("SNOWTHING_ACCESS");

        webSession("Bearer " + webAccess.getValue()).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("웹뷰 로그인은 세션과 로그인 유지 쿠키 없이 액세스, 리프레시 쿠키만 내린다")
    void webSession_NoSessionOrRememberMe() throws Exception {
        String appAccess = exchange(exchangeCode()).get("accessToken").asText();

        MvcResult result =
                webSession("Bearer " + appAccess).andExpect(status().isNoContent()).andReturn();

        assertThat(result.getResponse().getCookies())
                .extracting(Cookie::getName)
                .containsExactlyInAnyOrder("SNOWTHING_ACCESS", "SNOWTHING_REFRESH");
        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    @DisplayName("앱에서 로그아웃하면 웹뷰 로그인도 재발급이 막혀 끊긴다")
    void webSession_AppLogout_EndsWebview() throws Exception {
        String appAccess = exchange(exchangeCode()).get("accessToken").asText();
        Cookie refresh = webviewRefresh(appAccess);
        webRefresh(refresh).andExpect(status().isNoContent());
        Cookie rotated =
                webRefresh(webviewRefresh(appAccess))
                        .andReturn()
                        .getResponse()
                        .getCookie("SNOWTHING_REFRESH");

        postJson("/api/v1/auth/app/logout", Map.of("accessToken", appAccess))
                .andExpect(status().isNoContent());

        webRefresh(rotated).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("같은 앱 로그인으로 웹뷰 로그인을 다시 만들면 이전 웹뷰 로그인은 지워진다(쌓이지 않음)")
    void webSession_SecondCallReplacesFirst() throws Exception {
        String appAccess = exchange(exchangeCode()).get("accessToken").asText();
        Cookie first = webviewRefresh(appAccess);
        Cookie second = webviewRefresh(appAccess);

        webRefresh(first).andExpect(status().isUnauthorized());
        webRefresh(second).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("유예 재회전 도둑: 정상 기기가 먼저 쓰면 도둑 값이 재사용으로 걸려 앱과 웹뷰 모두 끊긴다")
    void refresh_GraceThief_LegitFirst_AllRevoked() throws Exception {
        JsonNode tokens = exchange(exchangeCode());
        String p0 = tokens.get("refreshToken").asText();
        Cookie webview = webviewRefresh(tokens.get("accessToken").asText());
        String legit = refreshOk(p0); // 정상 기기
        String thief = refreshOk(p0); // P0를 훔친 쪽이 60초 안에 재발급

        String legitNext = refreshOk(legit);
        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", thief))
                .andExpect(status().isUnauthorized());

        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", legitNext))
                .andExpect(status().isUnauthorized());
        webRefresh(webview).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("유예 재회전 도둑: 도둑이 먼저 쓰면 정상 기기 값이 재사용으로 걸려 모두 끊긴다")
    void refresh_GraceThief_ThiefFirst_AllRevoked() throws Exception {
        String p0 = exchange(exchangeCode()).get("refreshToken").asText();
        String legit = refreshOk(p0);
        String thief = refreshOk(p0);

        String thiefNext = refreshOk(thief);
        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", legit))
                .andExpect(status().isUnauthorized());

        postJson("/api/v1/auth/app/refresh", Map.of("refreshToken", thiefNext))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("같은 코드로 동시에 두 번 교환하면 하나만 성공한다")
    void exchange_Concurrent_OnlyOneSucceeds() throws Exception {
        String code = exchangeCode();
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<Integer> call =
                () -> {
                    start.await();
                    return postJson(
                                    "/api/v1/auth/app/exchange",
                                    Map.of("code", code, "codeVerifier", VERIFIER))
                            .andReturn()
                            .getResponse()
                            .getStatus();
                };
        try {
            var first = pool.submit(call);
            var second = pool.submit(call);
            start.countDown();
            assertThat(java.util.List.of(first.get(), second.get()))
                    .containsExactlyInAnyOrder(200, 401);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("교환 코드 발급은 앱 웹뷰 User-Agent가 아니면 403이다")
    void code_NotAppWebView_Forbidden() throws Exception {
        Cookie access = emailLogin().getResponse().getCookie("SNOWTHING_ACCESS");

        mockMvc.perform(
                        post("/api/v1/auth/app/code")
                                .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 Chrome/130")
                                .with(csrf())
                                .cookie(access)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                Map.of("codeChallenge", CHALLENGE))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_027"));
    }

    @Test
    @DisplayName("봇 위임 Bearer로는 교환 코드를 받지 못한다")
    void code_BotDelegationBearer_NotAuthenticated() throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/app/code")
                                        .header(HttpHeaders.USER_AGENT, APP_UA)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer bot.delegation.token")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        Map.of("codeChallenge", CHALLENGE))))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isBetween(400, 499);
    }
}
