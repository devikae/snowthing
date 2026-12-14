package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.dto.MemberLoginRequest;
import com.ikae.snowthing.domain.member.dto.MemberPasswordChangeRequest;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberResortRepository;
import com.ikae.snowthing.domain.member.repository.MemberRidingStyleRepository;
import com.ikae.snowthing.domain.member.service.MemberService;
import com.ikae.snowthing.global.security.MemberSessionRegistry;

/**
 * 재발급, 회전, 재사용 감지, 강제 로그아웃 보안 표(IKA-136, 설계 02_token.md "T4 재발급과 로그아웃"). 실제 Redis를 쓴다. 로컬은 docker
 * compose --profile redis up -d, CI는 워크플로의 redis 서비스다.
 *
 * <p>세션을 쓰지 않는 기기를 흉내 내려고 요청에는 토큰 쿠키만 싣는다(세션 쿠키 없음).
 */
@SpringBootTest(properties = "snowthing.auth.token.enabled=true")
@AutoConfigureMockMvc
class TokenRefreshIntegrationTest {

    private static final String EMAIL = "token-refresh@snowthing.com";
    private static final String PASSWORD = "Password123!";
    private static final String NEW_PASSWORD = "Password456!";
    private static final String ACCESS = "SNOWTHING_ACCESS";
    private static final String REFRESH = "SNOWTHING_REFRESH";
    private static final String REFRESH_PATH = "/api/v1/auth/refresh";
    private static final String ME = "/api/v1/members/me/settings";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberResortRepository memberResortRepository;
    @Autowired private MemberRidingStyleRepository memberRidingStyleRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private AccessTokenService accessTokenService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private MemberSessionRegistry memberSessionRegistry;
    @MockitoSpyBean private RefreshTokenStore refreshTokenStore;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(EMAIL)
                        .password(PASSWORD)
                        .nickname("재발급보더")
                        .build());
    }

    @AfterEach
    void tearDown() {
        reset(refreshTokenStore);
        cleanUp();
    }

    private void cleanUp() {
        jdbc.update("DELETE FROM persistent_logins");
        memberResortRepository.deleteAll();
        memberRidingStyleRepository.deleteAll();
        memberRepository.deleteAll();
        Set<String> keys = redis.keys("auth:rt:*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    @Test
    @DisplayName("재발급하면 204와 새 액세스, 새 리프레시 쿠키가 나오고 Redis 해시가 새 secret으로 바뀐다")
    void refresh_RotatesAndIssuesNewCookies() throws Exception {
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        String family = familyOf(refresh);

        MvcResult result = refresh(refresh).andExpect(status().isNoContent()).andReturn();

        Cookie newRefresh = result.getResponse().getCookie(REFRESH);
        Cookie newAccess = result.getResponse().getCookie(ACCESS);
        assertThat(newRefresh.getValue()).startsWith(family + ".").isNotEqualTo(refresh.getValue());
        assertThat(newRefresh.getPath()).isEqualTo(REFRESH_PATH);
        assertThat(newRefresh.isHttpOnly()).isTrue();
        assertThat(newRefresh.getMaxAge())
                .isBetween(
                        (int) Duration.ofDays(30).toSeconds() - 5,
                        (int) Duration.ofDays(30).toSeconds());
        assertThat(newAccess.isHttpOnly()).isTrue();
        AccessTokenClaims claims = accessTokenService.verify(newAccess.getValue()).orElseThrow();
        assertThat(claims.sessionId()).isEqualTo(family);

        Map<Object, Object> stored = redis.opsForHash().entries("auth:rt:fam:" + family);
        assertThat(stored)
                .containsEntry("current_hash", RefreshTokenStore.hash(secretOf(newRefresh)))
                .containsEntry("previous_hash", RefreshTokenStore.hash(secretOf(refresh)));
        // 새 액세스로 인증된다(세션 없이).
        mockMvc.perform(get(ME).cookie(newAccess)).andExpect(status().isOk());
        // 새 리프레시로 한 번 더 회전된다.
        refresh(newRefresh).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("재발급은 auth_time을 이어받아 최근 로그인을 만들지 않는다")
    void refresh_KeepsAuthTime() throws Exception {
        MvcResult login = login();
        Instant loginAuthTime =
                accessTokenService
                        .verify(login.getResponse().getCookie(ACCESS).getValue())
                        .orElseThrow()
                        .authTime();
        String family = familyOf(login.getResponse().getCookie(REFRESH));
        redis.opsForHash()
                .put(
                        "auth:rt:fam:" + family,
                        "auth_time",
                        Long.toString(loginAuthTime.minus(Duration.ofDays(3)).getEpochSecond()));

        MvcResult result =
                refresh(login.getResponse().getCookie(REFRESH))
                        .andExpect(status().isNoContent())
                        .andReturn();

        Instant refreshed =
                accessTokenService
                        .verify(result.getResponse().getCookie(ACCESS).getValue())
                        .orElseThrow()
                        .authTime();
        assertThat(refreshed).isEqualTo(loginAuthTime.minus(Duration.ofDays(3)));
    }

    @Test
    @DisplayName("리프레시 쿠키가 없으면 401, 형식이 틀리거나 모르는 family면 401과 두 쿠키 삭제")
    void refresh_MissingOrUnknown_Unauthorized() throws Exception {
        mockMvc.perform(post(REFRESH_PATH).with(csrf()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_020"));

        for (String value : List.of("garbage", ".", "abc.", "no-such-family.secret")) {
            MvcResult result =
                    refresh(new Cookie(REFRESH, value))
                            .andExpect(status().isUnauthorized())
                            .andReturn();
            assertThat(result.getResponse().getCookie(REFRESH).getMaxAge()).isZero();
            assertThat(result.getResponse().getCookie(ACCESS).getMaxAge()).isZero();
        }
    }

    @Test
    @DisplayName("CSRF 토큰 없는 재발급은 403이다")
    void refresh_WithoutCsrf_Forbidden() throws Exception {
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        mockMvc.perform(post(REFRESH_PATH).cookie(refresh)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("회전 뒤 60초 안에 바로 전 토큰이 오면 새 액세스만 내리고 회전하지 않는다(탭 여러 개)")
    void previousTokenWithinGrace_AccessOnly() throws Exception {
        Cookie first = login().getResponse().getCookie(REFRESH);
        Cookie second = refresh(first).andReturn().getResponse().getCookie(REFRESH);
        String family = familyOf(first);
        Object currentHash = redis.opsForHash().get("auth:rt:fam:" + family, "current_hash");

        MvcResult result = refresh(first).andExpect(status().isNoContent()).andReturn();

        assertThat(result.getResponse().getCookie(ACCESS)).isNotNull();
        assertThat(result.getResponse().getCookie(REFRESH)).isNull();
        assertThat(redis.opsForHash().get("auth:rt:fam:" + family, "current_hash"))
                .isEqualTo(currentHash);
        // 다른 탭이 받은 새 토큰은 계속 쓸 수 있다.
        refresh(second).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("회전 뒤 60초가 지나 바로 전 토큰이 오면 재사용으로 보고 그 회원의 모든 family와 세션을 지운다")
    void previousTokenAfterGrace_RevokesAll() throws Exception {
        MvcResult otherDevice = login();
        MockHttpSession otherSession = (MockHttpSession) otherDevice.getRequest().getSession(false);
        assertThat(otherSession).isNotNull();
        Cookie first = login().getResponse().getCookie(REFRESH);
        Cookie second = refresh(first).andReturn().getResponse().getCookie(REFRESH);
        String family = familyOf(first);
        long rotatedAt =
                Long.parseLong(
                        (String) redis.opsForHash().get("auth:rt:fam:" + family, "rotated_at"));
        redis.opsForHash()
                .put("auth:rt:fam:" + family, "rotated_at", Long.toString(rotatedAt - 61_000));

        MvcResult result = refresh(first).andExpect(status().isUnauthorized()).andReturn();

        assertThat(result.getResponse().getCookie(REFRESH).getMaxAge()).isZero();
        assertThat(redis.keys("auth:rt:*")).isEmpty();
        refresh(second).andExpect(status().isUnauthorized());
        refresh(otherDevice.getResponse().getCookie(REFRESH)).andExpect(status().isUnauthorized());
        // 로그인했던 세션도 끊겼다.
        assertThat(otherSession.isInvalid()).isTrue();
    }

    @Test
    @DisplayName("두 단계 전 토큰(60초 안이어도)이 오면 재사용으로 보고 모두 지운다")
    void tokenTwoRotationsOld_RevokesAll() throws Exception {
        Cookie first = login().getResponse().getCookie(REFRESH);
        Cookie second = refresh(first).andReturn().getResponse().getCookie(REFRESH);
        Cookie third = refresh(second).andReturn().getResponse().getCookie(REFRESH);

        refresh(first).andExpect(status().isUnauthorized());

        assertThat(redis.keys("auth:rt:*")).isEmpty();
        refresh(third).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("family id는 맞고 secret이 위조면 재사용으로 보고 모두 지운다")
    void forgedSecret_RevokesAll() throws Exception {
        Cookie refresh = login().getResponse().getCookie(REFRESH);

        refresh(new Cookie(REFRESH, familyOf(refresh) + ".forged-secret"))
                .andExpect(status().isUnauthorized());

        refresh(refresh).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("같은 토큰으로 동시에 온 재발급 두 건 중 하나만 회전하고 다른 하나는 유예로 처리된다")
    void concurrentRefresh_OnlyOneRotates() throws Exception {
        String value = login().getResponse().getCookie(REFRESH).getValue();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<RefreshTokenStore.RotationOutcome> task =
                () -> {
                    start.await();
                    return refreshTokenStore.rotate(value).outcome();
                };
        try {
            Future<RefreshTokenStore.RotationOutcome> a = pool.submit(task);
            Future<RefreshTokenStore.RotationOutcome> b = pool.submit(task);
            start.countDown();
            assertThat(List.of(a.get(), b.get()))
                    .containsExactlyInAnyOrder(
                            RefreshTokenStore.RotationOutcome.ROTATED,
                            RefreshTokenStore.RotationOutcome.GRACE);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("로그아웃한 family로는 재발급할 수 없다")
    void loggedOutFamily_Rejected() throws Exception {
        MvcResult login = login();
        mockMvc.perform(
                        post("/api/v1/auth/logout")
                                .with(csrf())
                                .cookie(login.getResponse().getCookie(ACCESS)))
                .andExpect(status().isOk());

        refresh(login.getResponse().getCookie(REFRESH)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 다른 기기의 재발급이 401이다")
    void passwordChange_RevokesOtherDevices() throws Exception {
        MvcResult deviceA = login();
        MvcResult deviceB = login();

        changePassword(deviceA.getResponse().getCookie(ACCESS)).andExpect(status().isNoContent());

        refresh(deviceB.getResponse().getCookie(REFRESH)).andExpect(status().isUnauthorized());
        refresh(deviceA.getResponse().getCookie(REFRESH)).andExpect(status().isUnauthorized());
        assertThat(redis.keys("auth:rt:*")).isEmpty();
    }

    @Test
    @DisplayName("비밀번호 변경 중 Redis 삭제가 실패하면 503이고 비밀번호는 바뀌지 않는다")
    void passwordChange_RedisDown_ServiceUnavailable() throws Exception {
        MvcResult device = login();
        doThrow(new RedisConnectionFailureException("down"))
                .when(refreshTokenStore)
                .deleteAllForMember(anyString());

        changePassword(device.getResponse().getCookie(ACCESS))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AUTH_023"));

        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(passwordEncoder.matches(PASSWORD, member.getPassword())).isTrue();
    }

    @Test
    @DisplayName("재발급 중 Redis가 실패하면 503이다(DB로 대신 처리하지 않음)")
    void refresh_RedisDown_ServiceUnavailable() throws Exception {
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        doThrow(new RedisConnectionFailureException("down"))
                .when(refreshTokenStore)
                .rotate(anyString(), anyBoolean());

        refresh(refresh)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AUTH_023"));
    }

    @Test
    @DisplayName("정지 회원은 재발급이 거절되고 그 family가 지워진다")
    void suspendedMember_RefreshRejected() throws Exception {
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        member.suspend();
        memberRepository.save(member);

        refresh(refresh).andExpect(status().isUnauthorized());

        assertThat(redis.hasKey("auth:rt:fam:" + familyOf(refresh))).isFalse();
    }

    @Test
    @DisplayName("강제 로그아웃(invalidateAll)은 세션이 없는 기기의 리프레시도 지운다")
    void invalidateAll_DeletesFamilies() throws Exception {
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();

        memberSessionRegistry.invalidateAll(member.getPublicId());

        assertThat(redis.keys("auth:rt:*")).isEmpty();
        refresh(refresh).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("일반 회원 재발급은 family TTL을 다시 30일로 늘린다(슬라이딩)")
    void normalMember_SlidingTtl() throws Exception {
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        String familyKey = "auth:rt:fam:" + familyOf(refresh);
        redis.expire(familyKey, Duration.ofDays(1));

        refresh(refresh).andExpect(status().isNoContent());

        assertThat(redis.getExpire(familyKey))
                .isBetween(Duration.ofDays(30).toSeconds() - 60, Duration.ofDays(30).toSeconds());
    }

    @Test
    @DisplayName("관리자 재발급은 유휴 60분으로 다시 걸고, 처음 발급 뒤 8시간을 넘으면 거절한다")
    void admin_IdleAndAbsolute() throws Exception {
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        member.changeRole(Role.ROLE_ADMIN);
        memberRepository.save(member);
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        String familyKey = "auth:rt:fam:" + familyOf(refresh);

        // 처음 발급이 7시간 30분 전이면 남은 절대 수명(30분)이 유휴 60분보다 짧다.
        long createdAt = Instant.now().minus(Duration.ofMinutes(450)).toEpochMilli();
        redis.opsForHash().put(familyKey, "created_at", Long.toString(createdAt));
        MvcResult result = refresh(refresh).andExpect(status().isNoContent()).andReturn();
        assertThat(redis.getExpire(familyKey))
                .isBetween(
                        Duration.ofMinutes(30).toSeconds() - 60,
                        Duration.ofMinutes(30).toSeconds());
        assertThat(result.getResponse().getCookie(REFRESH).getMaxAge())
                .isBetween(
                        (int) Duration.ofMinutes(29).toSeconds(),
                        (int) Duration.ofMinutes(30).toSeconds());

        // 8시간이 지나면 거절하고 family를 지운다.
        redis.opsForHash()
                .put(
                        familyKey,
                        "created_at",
                        Long.toString(
                                Instant.now()
                                        .minus(Duration.ofHours(8).plusMinutes(1))
                                        .toEpochMilli()));
        refresh(result.getResponse().getCookie(REFRESH)).andExpect(status().isUnauthorized());
        assertThat(redis.hasKey(familyKey)).isFalse();
    }

    @Test
    @DisplayName("관리자가 막 로그인하면 재발급 뒤 TTL은 유휴 60분이다")
    void admin_IdleTtlAfterRefresh() throws Exception {
        Member member = memberRepository.findByEmail(EMAIL).orElseThrow();
        member.changeRole(Role.ROLE_ADMIN);
        memberRepository.save(member);
        Cookie refresh = login().getResponse().getCookie(REFRESH);
        String familyKey = "auth:rt:fam:" + familyOf(refresh);

        refresh(refresh).andExpect(status().isNoContent());

        assertThat(redis.getExpire(familyKey))
                .isBetween(
                        Duration.ofMinutes(60).toSeconds() - 60,
                        Duration.ofMinutes(60).toSeconds());
    }

    @Test
    @DisplayName("Redis에는 리프레시 secret 원문이 없다(회전 뒤에도)")
    void noRawSecretInRedis() throws Exception {
        Cookie first = login().getResponse().getCookie(REFRESH);
        Cookie second = refresh(first).andReturn().getResponse().getCookie(REFRESH);
        Map<Object, Object> stored = redis.opsForHash().entries("auth:rt:fam:" + familyOf(first));

        assertThat(stored.values())
                .doesNotContain(
                        secretOf(first), secretOf(second), first.getValue(), second.getValue());
        assertThat(redis.keys("*" + secretOf(second) + "*")).isEmpty();
    }

    private ResultActions refresh(Cookie refresh) throws Exception {
        return mockMvc.perform(post(REFRESH_PATH).with(csrf()).cookie(refresh));
    }

    private ResultActions changePassword(Cookie access) throws Exception {
        return mockMvc.perform(
                put("/api/v1/members/me/password")
                        .with(csrf())
                        .cookie(access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                objectMapper.writeValueAsString(
                                        new MemberPasswordChangeRequest(PASSWORD, NEW_PASSWORD))));
    }

    private MvcResult login() throws Exception {
        MemberLoginRequest request =
                MemberLoginRequest.builder().email(EMAIL).password(PASSWORD).build();
        return mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
    }

    private static String familyOf(Cookie refresh) {
        return refresh.getValue().split("\\.")[0];
    }

    private static String secretOf(Cookie refresh) {
        return refresh.getValue().split("\\.")[1];
    }
}
