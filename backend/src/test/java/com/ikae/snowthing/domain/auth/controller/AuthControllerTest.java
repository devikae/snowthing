package com.ikae.snowthing.domain.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.auth.dto.MemberLoginRequest;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.service.MemberService;
import com.ikae.snowthing.global.config.websocket.ChatSessionRevocationRegistry;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTest {

    @Autowired
    private com.ikae.snowthing.global.security.token.AccessTokenService accessTokenService;

    @Autowired private MockMvc mockMvc;

    @Autowired private ObjectMapper objectMapper;

    @Autowired private MemberService memberService;

    @Autowired private MemberRepository memberRepository;

    @Autowired private ChatSessionRevocationRegistry chatSessionRevocationRegistry;

    @Autowired
    private com.ikae.snowthing.domain.member.repository.MemberResortRepository
            memberResortRepository;

    @Autowired
    private com.ikae.snowthing.domain.member.repository.MemberRidingStyleRepository
            memberRidingStyleRepository;

    @BeforeEach
    void setUp() {
        cleanUp();
        MemberSignUpRequest signUpRequest =
                MemberSignUpRequest.builder()
                        .email("sessionuser@snowthing.com")
                        .password("Password123!")
                        .nickname("세션보더")
                        .build();
        memberService.signUp(signUpRequest);
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    private void cleanUp() {
        memberResortRepository.deleteAll();
        memberRidingStyleRepository.deleteAll();
        memberRepository.deleteAll();
    }

    @Test
    @DisplayName("[검증 1] 올바른 로그인 요청 시 200 OK와 함께 회원 프로필이 반환되어야 한다")
    void login_Success() throws Exception {
        MemberLoginRequest loginRequest =
                MemberLoginRequest.builder()
                        .email("sessionuser@snowthing.com")
                        .password("Password123!")
                        .build();

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicId").exists())
                .andExpect(jsonPath("$.email").value("sessionuser@snowthing.com"))
                .andExpect(jsonPath("$.nickname").value("세션보더"))
                .andExpect(jsonPath("$.role").value("ROLE_USER"));
    }

    @Test
    @DisplayName("[검증 2] 비밀번호가 일치하지 않는 경우 401 Unauthorized 가 반환되어야 한다")
    void login_InvalidPassword_Returns401() throws Exception {
        MemberLoginRequest loginRequest =
                MemberLoginRequest.builder()
                        .email("sessionuser@snowthing.com")
                        .password("WrongPassword999!")
                        .build();

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_001"));
    }

    @Test
    @DisplayName("[검증 3] IKA-139 로그인은 서버 세션을 만들지 않는다. 들고 온 옛 세션 쿠키는 쓰지 않고 토큰 쿠키만 내려준다")
    void login_DoesNotCreateSession() throws Exception {
        MemberLoginRequest loginRequest =
                MemberLoginRequest.builder()
                        .email("sessionuser@snowthing.com")
                        .password("Password123!")
                        .build();

        MvcResult mvcResult =
                mockMvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .cookie(new Cookie("JSESSIONID", "BEFORE_LOGIN_SESSION_ID"))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(loginRequest)))
                        .andExpect(status().isOk())
                        .andReturn();

        assertThat(mvcResult.getRequest().getSession(false)).isNull();
        assertThat(mvcResult.getResponse().getCookie("JSESSIONID")).isNull();
        assertThat(mvcResult.getResponse().getCookie("SNOWTHING_ACCESS")).isNotNull();
        assertThat(mvcResult.getResponse().getCookie("SNOWTHING_REFRESH")).isNotNull();
    }

    @Test
    @DisplayName("[검증 4] 로그인 후 /api/v1/members/me 접근 성공, 로그아웃은 토큰 쿠키를 지우고 채팅 로그인 묶음을 폐기한다")
    void login_Me_And_Logout_Success() throws Exception {
        MemberLoginRequest loginRequest =
                MemberLoginRequest.builder()
                        .email("sessionuser@snowthing.com")
                        .password("Password123!")
                        .build();

        MvcResult loginResult =
                mockMvc.perform(
                                post("/api/v1/auth/login")
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(loginRequest)))
                        .andExpect(status().isOk())
                        .andReturn();

        Cookie access = loginResult.getResponse().getCookie("SNOWTHING_ACCESS");
        String sid = accessTokenService.verify(access.getValue()).orElseThrow().sessionId();

        mockMvc.perform(get("/api/v1/members/me").cookie(access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("sessionuser@snowthing.com"));

        MvcResult logout =
                mockMvc.perform(post("/api/v1/auth/logout").with(csrf()).cookie(access))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.message").value("LOGOUT_SUCCESS"))
                        .andReturn();

        assertThat(logout.getResponse().getCookie("SNOWTHING_ACCESS").getMaxAge()).isZero();
        assertThat(chatSessionRevocationRegistry.isRevoked(sid)).isTrue();
        // 쿠키가 지워진 브라우저는 다음 요청에 아무것도 싣지 않는다.
        mockMvc.perform(get("/api/v1/members/me")).andExpect(status().isUnauthorized());
    }
}
