package com.ikae.snowthing.domain.auth.apple;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.app.Pkce;
import com.ikae.snowthing.domain.auth.oauth2.OAuthUserProfile;
import com.ikae.snowthing.domain.auth.oauth2.PendingSocialSignUpStore;
import com.ikae.snowthing.domain.member.dto.MemberWithdrawalRequest;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberSocialAccount;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.entity.SocialProvider;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberSocialAccountRepository;
import com.ikae.snowthing.domain.member.service.MemberWithdrawalService;

/**
 * Apple 네이티브 로그인, 켜진 로그인 수단, 탈퇴 때 Apple 토큰 철회(IKA-150). Apple 서버는 AppleClient를 목으로 바꿔 대신한다. 실제
 * MySQL과 Redis를 쓴다.
 */
@SpringBootTest(properties = "snowthing.auth.token.enabled=true")
@AutoConfigureMockMvc
class AppleLoginIntegrationTest {

    private static final String VERIFIER = "apple-native-code-verifier-0123456789-abcdefghij";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberSocialAccountRepository socialAccountRepository;
    @Autowired private MemberWithdrawalService withdrawalService;
    @Autowired private ProviderTokenCipher cipher;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;
    @Autowired private PendingSocialSignUpStore pendingStore;
    @MockitoBean private AppleClient appleClient;

    @BeforeEach
    void setUp() {
        cleanUp();
        given(appleClient.isNativeConfigured()).willReturn(true);
        given(appleClient.isConfigured()).willReturn(true);
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    private void cleanUp() {
        jdbc.update("DELETE FROM member_social_account");
        jdbc.update("DELETE FROM persistent_logins");
        memberRepository.deleteAll();
        for (String pattern :
                new String[] {"auth:rt:*", "auth:app-code:*", "auth:oauth-pending:*"}) {
            Set<String> keys = redis.keys(pattern);
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        }
    }

    private Member appleMember(String storedToken) {
        Member member =
                memberRepository.save(
                        Member.builder()
                                .email("apple-user@privaterelay.appleid.com")
                                .nickname("애플보더")
                                .role(Role.ROLE_USER)
                                .status(MemberStatus.ACTIVE)
                                .build());
        socialAccountRepository.save(
                MemberSocialAccount.builder()
                        .member(member)
                        .provider(SocialProvider.APPLE)
                        .providerUserId("001234.apple")
                        .providerEmail("apple-user@privaterelay.appleid.com")
                        .connectedAt(LocalDateTime.now())
                        .providerRefreshToken(
                                storedToken == null ? null : cipher.encrypt(storedToken))
                        .build());
        return member;
    }

    private ResultActions nativeLogin(Map<String, Object> body) throws Exception {
        return mockMvc.perform(
                post("/api/v1/auth/apple/native")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)));
    }

    private void appleReturns(OAuthUserProfile profile) {
        given(appleClient.verifyNative(eq("identity"), eq("nonce"), any(), any()))
                .willReturn(profile);
    }

    @Test
    @DisplayName("기존 Apple 회원의 네이티브 로그인은 CSRF 없이 앱 토큰을 바로 주고 새 철회용 토큰을 저장한다")
    void native_ExistingMember_IssuesTokens() throws Exception {
        appleMember("org.snowthing.app old-rt");
        appleReturns(
                new OAuthUserProfile(
                        SocialProvider.APPLE,
                        "001234.apple",
                        "apple-user@privaterelay.appleid.com",
                        true,
                        null,
                        "org.snowthing.app new-rt"));

        nativeLogin(Map.of("identityToken", "identity", "nonce", "nonce", "authorizationCode", "c"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signupRequired").value(false))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());

        String stored =
                socialAccountRepository
                        .findByProviderAndProviderUserId(SocialProvider.APPLE, "001234.apple")
                        .orElseThrow()
                        .getProviderRefreshToken();
        assertThat(cipher.decrypt(stored)).isEqualTo("org.snowthing.app new-rt");
    }

    @Test
    @DisplayName("처음 온 사용자는 signupPath를 받고, 그 주소가 가입 대기 쿠키를 내려 동의 화면으로 보낸다")
    void native_NewUser_SignupPath() throws Exception {
        appleReturns(
                new OAuthUserProfile(
                        SocialProvider.APPLE,
                        "009999.new",
                        "new@privaterelay.appleid.com",
                        true,
                        "홍길동",
                        null));

        MvcResult result =
                nativeLogin(
                                Map.of(
                                        "identityToken",
                                        "identity",
                                        "nonce",
                                        "nonce",
                                        "codeChallenge",
                                        Pkce.s256(VERIFIER)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.signupRequired").value(true))
                        .andExpect(jsonPath("$.accessToken").doesNotExist())
                        .andReturn();
        String path =
                objectMapper
                        .readTree(result.getResponse().getContentAsString())
                        .get("signupPath")
                        .asText();
        assertThat(path).startsWith("/api/v1/auth/oauth2/apple/native-signup?ticket=");

        MvcResult opened = mockMvc.perform(get(path)).andExpect(status().isFound()).andReturn();
        assertThat(opened.getResponse().getRedirectedUrl()).endsWith("/signup/social");
        Cookie pending = opened.getResponse().getCookie(PendingSocialSignUpStore.COOKIE_NAME);
        assertThat(pending).isNotNull();
        assertThat(pending.getPath()).isEqualTo("/api/v1/auth/oauth2");

        mockMvc.perform(get("/api/v1/auth/oauth2/signup/pending").cookie(pending))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("APPLE"));
    }

    @Test
    @DisplayName("처음 온 사용자가 PKCE challenge를 보내지 않으면 400이다")
    void native_NewUserWithoutChallenge_BadRequest() throws Exception {
        appleReturns(
                new OAuthUserProfile(
                        SocialProvider.APPLE, "009999.new", "n@icloud.com", true, null, null));

        nativeLogin(Map.of("identityToken", "identity", "nonce", "nonce"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_029"));
    }

    @Test
    @DisplayName("없거나 만료된 가입 티켓은 로그인 화면으로 보낸다")
    void nativeSignup_UnknownTicket() throws Exception {
        MvcResult result =
                mockMvc.perform(get("/api/v1/auth/oauth2/apple/native-signup").param("ticket", "x"))
                        .andExpect(status().isFound())
                        .andReturn();

        assertThat(result.getResponse().getRedirectedUrl())
                .endsWith("/login?error=OAUTH_SIGNUP_EXPIRED");
    }

    @Test
    @DisplayName("켜진 로그인 수단에 Apple이 보인다")
    void providers_IncludesApple() throws Exception {
        mockMvc.perform(get("/api/v1/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providers[?(@ == 'APPLE')]").exists())
                .andExpect(jsonPath("$.nativeApple").value(true));
    }

    @Test
    @DisplayName("Apple 키가 없으면 켜진 로그인 수단에 Apple이 없다")
    void providers_WithoutApple() throws Exception {
        given(appleClient.isConfigured()).willReturn(false);
        given(appleClient.isNativeConfigured()).willReturn(false);

        mockMvc.perform(get("/api/v1/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providers[?(@ == 'APPLE')]").doesNotExist())
                .andExpect(jsonPath("$.nativeApple").value(false));
    }

    @Test
    @DisplayName("Apple 회원이 탈퇴하면 커밋 뒤 저장해 둔 토큰으로 철회한다")
    void withdraw_RevokesAppleToken() {
        Member member = appleMember("org.snowthing.web web-rt");
        given(appleClient.revoke(any())).willReturn(true);

        withdrawalService.withdraw(member.getId(), new MemberWithdrawalRequest(null, "탈퇴"));

        verify(appleClient, timeout(5000)).revoke("org.snowthing.web web-rt");
        assertThat(socialAccountRepository.findAllByMemberId(member.getId())).isEmpty();
    }

    @Test
    @DisplayName("가입 대기 중에도 Apple 리프레시 토큰은 Redis에 암호화돼 있고 꺼낼 때 풀린다")
    void native_NewUser_PendingTokenEncrypted() throws Exception {
        appleReturns(
                new OAuthUserProfile(
                        SocialProvider.APPLE,
                        "009999.enc",
                        "enc@privaterelay.appleid.com",
                        true,
                        null,
                        "org.snowthing.app plain-rt"));

        MvcResult result =
                nativeLogin(
                                Map.of(
                                        "identityToken",
                                        "identity",
                                        "nonce",
                                        "nonce",
                                        "codeChallenge",
                                        Pkce.s256(VERIFIER)))
                        .andExpect(status().isOk())
                        .andReturn();
        String path =
                objectMapper
                        .readTree(result.getResponse().getContentAsString())
                        .get("signupPath")
                        .asText();
        String id = path.substring(path.indexOf("ticket=") + "ticket=".length());
        String stored = redis.opsForValue().get("auth:oauth-pending:" + id);
        String plainField =
                java.util.Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                "org.snowthing.app plain-rt"
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(stored).isNotNull().doesNotContain(plainField);

        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest();
        request.setCookies(new Cookie(PendingSocialSignUpStore.COOKIE_NAME, id));
        assertThat(pendingStore.peek(request).orElseThrow().providerRefreshToken())
                .isEqualTo("org.snowthing.app plain-rt");
    }
}
