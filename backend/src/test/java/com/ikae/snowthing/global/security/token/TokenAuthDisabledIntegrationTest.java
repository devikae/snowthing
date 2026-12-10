package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.dto.MemberLoginRequest;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberResortRepository;
import com.ikae.snowthing.domain.member.repository.MemberRidingStyleRepository;
import com.ikae.snowthing.domain.member.service.MemberService;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** 플래그가 꺼진 기본 설정(운영 기본값)에서는 토큰 쿠키를 내려주지도 읽지도 않는다(IKA-134). */
@SpringBootTest
@AutoConfigureMockMvc
class TokenAuthDisabledIntegrationTest {

    private static final String EMAIL = "token-off@snowthing.com";
    private static final String PASSWORD = "Password123!";
    private static final String ME = "/api/v1/members/me/settings";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberResortRepository memberResortRepository;
    @Autowired private MemberRidingStyleRepository memberRidingStyleRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AccessTokenService accessTokenService;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(EMAIL)
                        .password(PASSWORD)
                        .nickname("꺼진보더")
                        .build());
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
    }

    @Test
    @DisplayName("로그인과 세션 요청에 토큰 쿠키가 없고 세션은 지금처럼 동작한다")
    void noTokenCookies() throws Exception {
        assertThat(accessTokenService.isEnabled()).isFalse();
        MvcResult login =
                mockMvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        MemberLoginRequest.builder()
                                                                .email(EMAIL)
                                                                .password(PASSWORD)
                                                                .build())))
                        .andExpect(status().isOk())
                        .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);

        MvcResult me =
                mockMvc.perform(get(ME).session(session)).andExpect(status().isOk()).andReturn();

        for (MvcResult result : new MvcResult[] {login, me}) {
            assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                    .noneMatch(header -> header.startsWith("SNOWTHING_ACCESS"))
                    .noneMatch(header -> header.startsWith("SNOWTHING_REFRESH"));
        }
    }

    @Test
    @DisplayName("액세스 쿠키가 와도 읽지 않아 401이다")
    void tokenCookieIgnored() throws Exception {
        ECKey key = new ECKeyGenerator(Curve.P_256).keyID("any").generate();
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256)
                                .keyID("any")
                                .type(JOSEObjectType.JWT)
                                .build(),
                        new JWTClaimsSet.Builder()
                                .issuer("snowthing")
                                .audience("snowthing-api")
                                .subject(
                                        memberRepository
                                                .findByEmail(EMAIL)
                                                .orElseThrow()
                                                .getPublicId())
                                .issueTime(new Date())
                                .expirationTime(
                                        Date.from(Instant.now().plus(Duration.ofMinutes(10))))
                                .build());
        jwt.sign(new ECDSASigner(key));

        mockMvc.perform(get(ME).cookie(new Cookie("SNOWTHING_ACCESS", jwt.serialize())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("플래그가 꺼져 있으면 재발급 주소는 404다(IKA-136)")
    void refreshEndpointDisabled() throws Exception {
        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                                .with(csrf())
                                .cookie(new Cookie("SNOWTHING_REFRESH", "family.secret")))
                .andExpect(status().isNotFound());
    }
}
