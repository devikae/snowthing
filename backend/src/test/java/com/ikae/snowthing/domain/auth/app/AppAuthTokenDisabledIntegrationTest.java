package com.ikae.snowthing.domain.auth.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.MemberResortRepository;
import com.ikae.snowthing.domain.member.repository.MemberRidingStyleRepository;
import com.ikae.snowthing.domain.member.service.MemberService;

/**
 * 토큰 인증 플래그(SNOWTHING_TOKEN_AUTH_ENABLED)가 꺼진 상태의 앱 로그인(IKA-148). 앱 로그인은 통째로 꺼지고(503 AUTH_026) 웹
 * 로그인은 세션으로 그대로 된다. 웹뷰에 쿠키를 반쯤 만드는 일이 없다.
 */
@SpringBootTest(properties = "snowthing.auth.token.enabled=false")
@AutoConfigureMockMvc
class AppAuthTokenDisabledIntegrationTest {

    private static final String EMAIL = "app-flag-off@snowthing.com";
    private static final String APP_UA = "Mozilla/5.0 Mobile SnowThingApp/1.0.0";

    @Autowired private MockMvc mockMvc;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberResortRepository memberResortRepository;
    @Autowired private MemberRidingStyleRepository memberRidingStyleRepository;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        cleanUp();
        memberService.signUp(
                MemberSignUpRequest.builder()
                        .email(EMAIL)
                        .password("Password123!")
                        .nickname("플래그보더")
                        .build());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM persistent_logins");
        memberResortRepository.deleteAll();
        memberRidingStyleRepository.deleteAll();
        memberRepository.deleteAll();
    }

    @Test
    @DisplayName("앱 시작은 웹 로그인 화면으로 APP_LOGIN_UNAVAILABLE을 보낸다")
    void authorizeApp_Unavailable() throws Exception {
        MvcResult result =
                mockMvc.perform(
                                get("/api/v1/auth/oauth2/authorize/google")
                                        .param("app", "1")
                                        .param("code_challenge", "a".repeat(43))
                                        .param("code_challenge_method", "S256"))
                        .andExpect(status().isFound())
                        .andReturn();

        assertThat(result.getResponse().getRedirectedUrl())
                .contains("error=APP_LOGIN_UNAVAILABLE");
    }

    @Test
    @DisplayName("교환과 웹뷰 로그인은 503 AUTH_026이고 쿠키를 만들지 않는다")
    void exchangeAndWebSession_Unavailable() throws Exception {
        mockMvc.perform(
                        post("/api/v1/auth/app/exchange")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"code\":\"x\",\"codeVerifier\":\"y\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AUTH_026"));

        MvcResult webSession =
                mockMvc.perform(
                                post("/api/v1/auth/app/web-session")
                                        .header(HttpHeaders.USER_AGENT, APP_UA)
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer x.y.z"))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.code").value("AUTH_026"))
                        .andReturn();
        assertThat(webSession.getResponse().getCookies()).isEmpty();
    }

    @Test
    @DisplayName("웹뷰에서 이메일 로그인은 세션으로 되지만 앱 코드는 503이다")
    void code_WebLoginWorksButAppCodeUnavailable() throws Exception {
        MvcResult login =
                mockMvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"email\":\""
                                                        + EMAIL
                                                        + "\",\"password\":\"Password123!\"}"))
                        .andExpect(status().isOk())
                        .andReturn();
        assertThat(login.getResponse().getCookie("SNOWTHING_ACCESS")).isNull();

        mockMvc.perform(
                        post("/api/v1/auth/app/code")
                                .header(HttpHeaders.USER_AGENT, APP_UA)
                                .session(
                                        (org.springframework.mock.web.MockHttpSession)
                                                login.getRequest().getSession())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"codeChallenge\":\"" + "a".repeat(43) + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AUTH_026"));
    }
}
