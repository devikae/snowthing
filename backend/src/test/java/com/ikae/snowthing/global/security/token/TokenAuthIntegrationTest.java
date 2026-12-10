package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.Filter;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.dto.MemberLoginRequest;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberResortRepository;
import com.ikae.snowthing.domain.member.repository.MemberRidingStyleRepository;
import com.ikae.snowthing.domain.member.service.MemberService;
import com.ikae.snowthing.global.security.ApiTokenAuthenticationFilter;
import com.ikae.snowthing.global.security.BotDelegationAuthenticationFilter;
import com.ikae.snowthing.global.security.RecentAuthentication;
import com.ikae.snowthing.global.security.SnowthingRememberMeServices;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * 토큰 인증 보안 표(IKA-134). 플래그를 켠 상태에서 세션만, 토큰만, 둘 다, 토큰 없음과 잘못된 토큰, 회원 상태별 결과를 확인한다.
 *
 * <p>리프레시 저장은 실제 Redis를 쓴다. 로컬은 docker compose --profile redis up -d, CI는 워크플로의 redis 서비스다.
 */
@SpringBootTest(properties = "snowthing.auth.token.enabled=true")
@AutoConfigureMockMvc
class TokenAuthIntegrationTest {

    private static final String EMAIL = "token-auth@snowthing.com";
    private static final String OTHER_EMAIL = "token-other@snowthing.com";
    private static final String PASSWORD = "Password123!";
    private static final String ME = "/api/v1/members/me/settings";
    private static final String PUBLIC_API = "/api/v1/posts";
    private static final String ADMIN_API = "/api/v1/admin/action-logs";
    private static final String ACCESS = "SNOWTHING_ACCESS";
    private static final String REFRESH = "SNOWTHING_REFRESH";
    private static final String REFRESH_PATH = "/api/v1/auth/refresh";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberResortRepository memberResortRepository;
    @Autowired private MemberRidingStyleRepository memberRidingStyleRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private AccessTokenService accessTokenService;
    @Autowired private FilterChainProxy filterChainProxy;

    @BeforeEach
    void setUp() {
        cleanUp();
        signUp(EMAIL, "토큰보더");
        signUp(OTHER_EMAIL, "다른보더");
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
        deleteRefreshKeys();
    }

    private void deleteRefreshKeys() {
        Set<String> keys = redis.keys("auth:rt:*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    @Test
    @DisplayName("로그인하면 세션과 함께 HttpOnly, SameSite=Lax 액세스 쿠키(/, 30일)와 리프레시 쿠키(재발급 경로, 30일)를 내려준다")
    void login_IssuesBothCookies() throws Exception {
        MvcResult result = login(EMAIL);

        Cookie access = result.getResponse().getCookie(ACCESS);
        assertThat(access).isNotNull();
        assertThat(access.isHttpOnly()).isTrue();
        assertThat(access.getPath()).isEqualTo("/");
        // 쿠키 수명은 리프레시와 같다. 인증 수명은 JWT exp(15분)가 정한다.
        assertThat(access.getMaxAge()).isEqualTo((int) Duration.ofDays(30).toSeconds());
        assertThat(access.getAttribute("SameSite")).isEqualTo("Lax");
        // 테스트는 로컬과 같이 http라 Secure를 끈다(snowthing.web.secure-cookies=false). 운영 프로필은 true.
        assertThat(access.getSecure()).isFalse();

        Cookie refresh = result.getResponse().getCookie(REFRESH);
        assertThat(refresh).isNotNull();
        assertThat(refresh.isHttpOnly()).isTrue();
        assertThat(refresh.getPath()).isEqualTo(REFRESH_PATH);
        assertThat(refresh.getMaxAge()).isEqualTo((int) Duration.ofDays(30).toSeconds());
        assertThat(refresh.getAttribute("SameSite")).isEqualTo("Lax");
        // 세션 로그인과 로그인 유지 쿠키도 그대로다.
        assertThat(result.getRequest().getSession(false)).isNotNull();
        assertThat(result.getResponse().getCookie(SnowthingRememberMeServices.COOKIE_NAME))
                .isNotNull();
    }

    @Test
    @DisplayName(
            "액세스 토큰은 ES256과 kid, 클레임은 iss, aud, sub(공개 ID), sid, auth_time, iat, exp(15분), jti이고 이메일과 권한은 없다")
    void accessToken_ClaimsAndHeader() throws Exception {
        Instant before = Instant.now().minusSeconds(1);
        MvcResult login = login(EMAIL);
        SignedJWT jwt = SignedJWT.parse(login.getResponse().getCookie(ACCESS).getValue());
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();

        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(jwt.getHeader().getKeyID()).isNotBlank();
        assertThat(claims.getIssuer()).isEqualTo("snowthing");
        assertThat(claims.getAudience()).containsExactly("snowthing-api");
        assertThat(claims.getSubject()).isEqualTo(member.getPublicId());
        assertThat(Instant.ofEpochSecond(claims.getLongClaim("auth_time")))
                .isAfterOrEqualTo(before.minusSeconds(1));
        assertThat(claims.getJWTID()).isNotBlank();
        // sid는 리프레시 쿠키의 familyId와 같다.
        String family = login.getResponse().getCookie(REFRESH).getValue().split("\\.")[0];
        assertThat(claims.getStringClaim("sid")).isEqualTo(family);
        assertThat(
                        Duration.between(
                                claims.getIssueTime().toInstant(),
                                claims.getExpirationTime().toInstant()))
                .isEqualTo(Duration.ofMinutes(15));
        assertThat(claims.getClaims()).doesNotContainKeys("role", "email", "nickname");
        // IKA-138 point-service가 잔액을 읽는 회원 내부 id.
        assertThat(claims.getLongClaim("mid")).isEqualTo(member.getId());
        assertThat(jwt.getPayload().toString()).doesNotContain(EMAIL);
    }

    @Test
    @DisplayName("리프레시는 {familyId}.{secret}이고 Redis에는 secret의 SHA-256만 30일 TTL로, 회원 목록에 family를 둔다")
    void refreshToken_StoredHashedWithMemberTtl() throws Exception {
        String value = login(EMAIL).getResponse().getCookie(REFRESH).getValue();
        String[] parts = value.split("\\.");
        assertThat(parts).hasSize(2);
        String family = parts[0];
        String secret = parts[1];
        // secret은 256비트 무작위 값(base64url 43자)
        assertThat(Base64.getUrlDecoder().decode(secret)).hasSize(32);

        String familyKey = "auth:rt:fam:" + family;
        Map<Object, Object> stored = redis.opsForHash().entries(familyKey);
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(stored)
                .containsEntry("member", member.getPublicId())
                .containsEntry("admin", "0")
                .containsEntry("current_hash", RefreshTokenStore.hash(secret))
                .containsKeys("auth_time", "created_at", "previous_hash", "rotated_at");
        assertThat(redis.getExpire(familyKey))
                .isBetween(Duration.ofDays(30).toSeconds() - 60, Duration.ofDays(30).toSeconds());
        String memberKey = "auth:rt:member:" + member.getPublicId();
        assertThat(redis.opsForSet().members(memberKey)).containsExactly(family);
        assertThat(redis.getExpire(memberKey))
                .isBetween(Duration.ofDays(30).toSeconds() - 60, Duration.ofDays(30).toSeconds());
        // secret 원문은 어디에도 키나 값으로 남지 않는다.
        assertThat(redis.keys("*" + secret + "*")).isEmpty();
        assertThat(stored.values()).doesNotContain(secret, value);
    }

    @Test
    @DisplayName("관리자는 리프레시 family TTL 60분, 두 쿠키 수명 8시간(절대 상한)이다")
    void adminRefreshToken_UsesAdminPolicy() throws Exception {
        changeRole(EMAIL, Role.ROLE_ADMIN);

        MvcResult login = login(EMAIL);
        Cookie refresh = login.getResponse().getCookie(REFRESH);
        Cookie access = login.getResponse().getCookie(ACCESS);

        assertThat(refresh.getMaxAge()).isEqualTo((int) Duration.ofHours(8).toSeconds());
        assertThat(access.getMaxAge()).isEqualTo((int) Duration.ofHours(8).toSeconds());
        String familyKey = "auth:rt:fam:" + refresh.getValue().split("\\.")[0];
        assertThat(redis.opsForHash().entries(familyKey)).containsEntry("admin", "1");
        assertThat(redis.getExpire(familyKey))
                .isBetween(
                        Duration.ofMinutes(60).toSeconds() - 60,
                        Duration.ofMinutes(60).toSeconds());
    }

    @Test
    @DisplayName("액세스 쿠키만으로 인증되고 세션을 만들지 않는다")
    void tokenOnly_AuthenticatesWithoutSession() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);

        MvcResult result =
                mockMvc.perform(get(ME).cookie(access)).andExpect(status().isOk()).andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(header -> header.startsWith("JSESSIONID"))
                .noneMatch(header -> header.startsWith(ACCESS))
                .noneMatch(header -> header.startsWith(REFRESH))
                .noneMatch(header -> header.startsWith(SnowthingRememberMeServices.COOKIE_NAME));
    }

    @Test
    @DisplayName("로그인 유지 쿠키가 함께 와도 액세스 토큰으로 인증되면 자동 로그인으로 세션을 만들지 않는다")
    void tokenWithRememberMe_DoesNotCreateSession() throws Exception {
        MvcResult login = login(EMAIL);
        Cookie access = login.getResponse().getCookie(ACCESS);
        Cookie rememberMe = login.getResponse().getCookie(SnowthingRememberMeServices.COOKIE_NAME);

        MvcResult result =
                mockMvc.perform(get(ME).cookie(access, rememberMe))
                        .andExpect(status().isOk())
                        .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    @DisplayName("세션만 있는 요청은 그대로 인증되고, 강제 로그아웃 없이 액세스, 리프레시 쿠키를 한 번만 받는다")
    void sessionOnly_WorksAndIsUpgradedOnce() throws Exception {
        // 로그인 응답의 쿠키를 버려 이 기능 배포 전에 로그인한 세션을 흉내 낸다.
        MockHttpSession session = (MockHttpSession) login(EMAIL).getRequest().getSession(false);
        deleteRefreshKeys();

        MvcResult first =
                mockMvc.perform(get(ME).session(session)).andExpect(status().isOk()).andReturn();
        Cookie access = first.getResponse().getCookie(ACCESS);
        Cookie refresh = first.getResponse().getCookie(REFRESH);
        assertThat(access).isNotNull();
        assertThat(refresh).isNotNull();
        AccessTokenClaims claims = accessTokenService.verify(access.getValue()).orElseThrow();
        assertThat(redis.hasKey("auth:rt:fam:" + claims.sessionId())).isTrue();
        // 세션에 로그인 시각이 있으므로 auth_time은 그 시각이다.
        assertThat(claims.authTime()).isAfter(Instant.now().minus(Duration.ofMinutes(1)));

        // 받은 토큰만으로도 인증된다.
        mockMvc.perform(get(ME).cookie(access)).andExpect(status().isOk());

        // 받은 쿠키와 함께 오면 다시 내려주지 않는다.
        MvcResult second =
                mockMvc.perform(get(ME).session(session).cookie(access))
                        .andExpect(status().isOk())
                        .andReturn();
        assertThat(second.getResponse().getCookie(ACCESS)).isNull();
        assertThat(second.getResponse().getCookie(REFRESH)).isNull();

        // JWT가 만료된 쿠키여도 서명이 맞으면 이미 받은 것으로 본다(재발급은 T4).
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        String expired =
                accessTokenService.issueAt(
                        member.getPublicId(),
                        claims.sessionId(),
                        Instant.now(),
                        Instant.now().minus(Duration.ofMinutes(20)));
        MvcResult third =
                mockMvc.perform(get(ME).session(session).cookie(new Cookie(ACCESS, expired)))
                        .andExpect(status().isOk())
                        .andReturn();
        assertThat(third.getResponse().getCookie(ACCESS)).isNull();
        assertThat(redis.keys("auth:rt:fam:*")).hasSize(1);
    }

    @Test
    @DisplayName("로그인 유지 쿠키로 다시 만든 세션은 로그인 시각이 없어 auth_time을 최근 로그인 아님(0)으로 둔다")
    void rememberMeSession_AuthTimeIsNotRecent() throws Exception {
        Cookie rememberMe =
                login(EMAIL).getResponse().getCookie(SnowthingRememberMeServices.COOKIE_NAME);
        MockHttpSession autoLoginSession =
                (MockHttpSession)
                        mockMvc.perform(get(ME).cookie(rememberMe))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getRequest()
                                .getSession(false);

        MvcResult upgraded =
                mockMvc.perform(get(ME).session(autoLoginSession))
                        .andExpect(status().isOk())
                        .andReturn();

        Cookie access = upgraded.getResponse().getCookie(ACCESS);
        assertThat(access).isNotNull();
        assertThat(accessTokenService.verify(access.getValue()).orElseThrow().authTime())
                .isEqualTo(Instant.EPOCH);
        MvcResult tokenOnly =
                mockMvc.perform(get(ME).cookie(access)).andExpect(status().isOk()).andReturn();
        assertThat(
                        RecentAuthentication.isWithin(
                                tokenOnly.getRequest(), Instant.now(), Duration.ofMinutes(10)))
                .isFalse();
    }

    @Test
    @DisplayName("세션과 맞는 액세스 쿠키가 함께 오면 인증되고 쿠키를 다시 내려주지 않는다")
    void sessionAndToken_Works() throws Exception {
        MvcResult login = login(EMAIL);
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        Cookie access = login.getResponse().getCookie(ACCESS);

        MvcResult result =
                mockMvc.perform(get(ME).session(session).cookie(access))
                        .andExpect(status().isOk())
                        .andReturn();

        assertThat(result.getResponse().getCookie(ACCESS)).isNull();
        assertThat(result.getResponse().getCookie(REFRESH)).isNull();
    }

    @Test
    @DisplayName("세션이 있으면 세션이 우선이다. 다른 회원의 액세스 쿠키가 와도 세션 회원으로 인증되고 세션 회원 토큰으로 바꿔 준다")
    void sessionWinsOverOtherMembersToken() throws Exception {
        MockHttpSession session = (MockHttpSession) login(EMAIL).getRequest().getSession(false);
        Cookie otherAccess = login(OTHER_EMAIL).getResponse().getCookie(ACCESS);
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();

        MvcResult result =
                mockMvc.perform(get(ME).session(session).cookie(otherAccess))
                        .andExpect(status().isOk())
                        .andReturn();

        Cookie replaced = result.getResponse().getCookie(ACCESS);
        assertThat(replaced).isNotNull();
        assertThat(accessTokenService.verify(replaced.getValue()).orElseThrow().publicId())
                .isEqualTo(member.getPublicId());
    }

    @Test
    @DisplayName("토큰도 세션도 없으면 보호된 API는 지금처럼 401 AUTH_020, 공개 API는 200이다")
    void noToken_Unauthorized() throws Exception {
        mockMvc.perform(get(ME))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_020"));
        mockMvc.perform(get(PUBLIC_API)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("만료된 액세스 토큰만 있으면 보호된 API는 401 TOKEN_EXPIRED(AUTH_022), 공개 API는 200이다")
    void expiredToken_Unauthorized() throws Exception {
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        String expired =
                accessTokenService.issueAt(
                        member.getPublicId(),
                        "family-1",
                        Instant.now(),
                        Instant.now().minus(Duration.ofMinutes(20)));

        mockMvc.perform(get(ME).cookie(new Cookie(ACCESS, expired)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_022"));
        mockMvc.perform(get(PUBLIC_API).cookie(new Cookie(ACCESS, expired)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("같은 kid로 다른 키가 서명한 위조 토큰은 401 AUTH_020이다")
    void forgedSignature_Unauthorized() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);
        SignedJWT valid = SignedJWT.parse(access.getValue());
        ECKey attacker =
                new ECKeyGenerator(Curve.P_256).keyID(valid.getHeader().getKeyID()).generate();

        String forged = sign(attacker, valid.getJWTClaimsSet());

        mockMvc.perform(get(ME).cookie(new Cookie(ACCESS, forged)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_020"));
    }

    @Test
    @DisplayName("모르는 kid로 서명한 토큰은 401이다")
    void unknownKid_Unauthorized() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);
        JWTClaimsSet claims = SignedJWT.parse(access.getValue()).getJWTClaimsSet();
        ECKey other = new ECKeyGenerator(Curve.P_256).keyID("unknown-kid").generate();

        mockMvc.perform(get(ME).cookie(new Cookie(ACCESS, sign(other, claims))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("sub를 바꾼 토큰, alg none, HS256으로 바꾼 토큰(알고리즘 혼동), 깨진 토큰은 500 없이 401이다")
    void tamperedClaims_Unauthorized() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);
        SignedJWT valid = SignedJWT.parse(access.getValue());
        String[] parts = access.getValue().split("\\.");
        Member other = memberRepository.findByEmail(OTHER_EMAIL).orElseThrow();
        JWTClaimsSet changed =
                new JWTClaimsSet.Builder(valid.getJWTClaimsSet())
                        .subject(other.getPublicId())
                        .build();
        String payload =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(changed.toString().getBytes());
        String tampered = parts[0] + "." + payload + "." + parts[2];
        String noneHeader =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes());
        String algNone = noneHeader + "." + payload + ".";
        SignedJWT hs256 =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.HS256)
                                .keyID(valid.getHeader().getKeyID())
                                .type(JOSEObjectType.JWT)
                                .build(),
                        valid.getJWTClaimsSet());
        hs256.sign(new MACSigner("a".repeat(32)));

        for (String token :
                List.of(
                        tampered,
                        algNone,
                        hs256.serialize(),
                        "not-a-jwt",
                        parts[0] + "." + parts[1])) {
            mockMvc.perform(get(ME).cookie(new Cookie(ACCESS, token)))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("정지된 회원은 유효한 토큰이 있어도 401이다")
    void suspendedMember_Rejected() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        member.suspend();
        memberRepository.save(member);

        mockMvc.perform(get(ME).cookie(access)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("탈퇴한 회원은 유효한 토큰이 있어도 401이다")
    void withdrawnMember_Rejected() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        member.withdraw("withdrawn-" + member.getPublicId() + "@invalid", "탈퇴회원");
        memberRepository.save(member);

        mockMvc.perform(get(ME).cookie(access)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("권한은 토큰이 아니라 DB를 따른다. 관리자 지정과 해제가 다음 요청부터 반영된다")
    void roleComesFromDatabaseNotToken() throws Exception {
        Cookie userToken = login(EMAIL).getResponse().getCookie(ACCESS);
        mockMvc.perform(get(ADMIN_API).cookie(userToken)).andExpect(status().isForbidden());

        changeRole(EMAIL, Role.ROLE_ADMIN);
        mockMvc.perform(get(ADMIN_API).cookie(userToken)).andExpect(status().isOk());

        changeRole(EMAIL, Role.ROLE_USER);
        mockMvc.perform(get(ADMIN_API).cookie(userToken)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Bearer 헤더는 봇 위임, API 토큰 필터가 맡고 액세스 쿠키를 읽지 않는다")
    void bearerHeaderGoesToHeaderFilters() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);

        // 봇 위임 토큰 형식(snt_가 아닌 Bearer). 테스트는 봇이 꺼져 있어 봇 필터가 401로 끝낸다. 쿠키로 인증되지 않는다.
        mockMvc.perform(
                        get(PUBLIC_API)
                                .cookie(access)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer eyJ.not.valid"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_001"));
        // API 토큰 형식이면 API 토큰 필터가 401로 끝낸다.
        mockMvc.perform(
                        get("/api/v1/admin/search/evidence")
                                .cookie(access)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer snt_" + "A".repeat(43)))
                .andExpect(status().isUnauthorized());
        // 같은 쿠키만 보내면 그대로 인증된다.
        mockMvc.perform(get(ME).cookie(access)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("필터 순서: CSRF, 로그아웃, API 토큰, 봇 위임 다음에 액세스 토큰, 그다음 로그인 유지")
    void filterOrderIsLocked() {
        List<Object> order =
                filterChainProxy.getFilterChains().get(0).getFilters().stream()
                        .<Object>map(Filter::getClass)
                        .toList();
        int csrf = order.indexOf(CsrfFilter.class);
        int logout = order.indexOf(LogoutFilter.class);
        int apiToken = order.indexOf(ApiTokenAuthenticationFilter.class);
        int bot = order.indexOf(BotDelegationAuthenticationFilter.class);
        int accessToken = order.indexOf(AccessTokenAuthenticationFilter.class);
        int rememberMe = order.indexOf(RememberMeAuthenticationFilter.class);

        assertThat(List.of(csrf, logout, apiToken, bot, accessToken, rememberMe))
                .doesNotContain(-1)
                .isSorted();
    }

    @Test
    @DisplayName("토큰 쿠키가 있어도 CSRF 토큰 없는 POST는 403이다")
    void tokenCookiePostWithoutCsrf_Forbidden() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);

        mockMvc.perform(post("/api/v1/auth/logout").cookie(access))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("auth_time이 요청 속성으로 들어가 토큰 인증에서도 최근 로그인(10분) 판단이 된다")
    void authTimeSupportsRecentAuthentication() throws Exception {
        Cookie access = login(EMAIL).getResponse().getCookie(ACCESS);

        MvcResult result =
                mockMvc.perform(get(ME).cookie(access)).andExpect(status().isOk()).andReturn();

        assertThat(result.getRequest().getAttribute(RecentAuthentication.TOKEN_AUTH_TIME_ATTRIBUTE))
                .isInstanceOf(Instant.class);
        assertThat(
                        RecentAuthentication.isWithin(
                                result.getRequest(), Instant.now(), Duration.ofMinutes(10)))
                .isTrue();
        assertThat(
                        RecentAuthentication.isWithin(
                                result.getRequest(),
                                Instant.now().plus(Duration.ofMinutes(11)),
                                Duration.ofMinutes(10)))
                .isFalse();
    }

    @Test
    @DisplayName("로그아웃하면 두 쿠키를 지우고, 만료된 액세스 쿠키의 sid로도 Redis family를 지운다")
    void logout_ClearsCookiesAndFamilyBySid() throws Exception {
        MvcResult login = login(EMAIL);
        String sid =
                accessTokenService
                        .verify(login.getResponse().getCookie(ACCESS).getValue())
                        .orElseThrow()
                        .sessionId();
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        String expired =
                accessTokenService.issueAt(
                        member.getPublicId(),
                        sid,
                        Instant.now(),
                        Instant.now().minus(Duration.ofMinutes(20)));
        assertThat(redis.hasKey("auth:rt:fam:" + sid)).isTrue();

        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/logout")
                                        .with(csrf())
                                        .cookie(new Cookie(ACCESS, expired)))
                        .andExpect(status().isOk())
                        .andReturn();

        assertThat(result.getResponse().getCookie(ACCESS).getMaxAge()).isZero();
        Cookie refresh = result.getResponse().getCookie(REFRESH);
        assertThat(refresh.getMaxAge()).isZero();
        assertThat(refresh.getPath()).isEqualTo(REFRESH_PATH);
        assertThat(redis.hasKey("auth:rt:fam:" + sid)).isFalse();
        assertThat(redis.opsForSet().members("auth:rt:member:" + member.getPublicId()))
                .doesNotContain(sid);
    }

    private String sign(ECKey key, JWTClaimsSet claims) throws Exception {
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256)
                                .keyID(key.getKeyID())
                                .type(JOSEObjectType.JWT)
                                .build(),
                        new JWTClaimsSet.Builder(claims)
                                .issueTime(new Date())
                                .expirationTime(
                                        Date.from(Instant.now().plus(Duration.ofMinutes(10))))
                                .build());
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    private void signUp(String email, String nickname) {
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(email)
                        .password(PASSWORD)
                        .nickname(nickname)
                        .build());
    }

    private void changeRole(String email, Role role) {
        Member member = memberRepository.findByEmail(email).orElseThrow();
        member.changeRole(role);
        memberRepository.save(member);
    }

    private MvcResult login(String email) throws Exception {
        MemberLoginRequest request =
                MemberLoginRequest.builder().email(email).password(PASSWORD).build();
        return mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
    }
}
