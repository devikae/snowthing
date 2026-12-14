package com.ikae.snowthing.domain.auth.app;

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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.ikae.snowthing.global.security.SharedRequestLimiter;

/** 앱 로그인 API 요청 한도(IKA-148). 이 클래스만 한도를 켠다. */
@SpringBootTest(
        properties = {
            "snowthing.auth.token.enabled=true",
            "snowthing.auth.app.rate-limit-enabled=true"
        })
@AutoConfigureMockMvc
class AppRequestLimitIntegrationTest {

    private static final String IP_KEY = "app-auth:ip:127.0.0.1";

    @Autowired private MockMvc mockMvc;
    @Autowired private SharedRequestLimiter sharedLimiter;

    @BeforeEach
    @AfterEach
    void reset() {
        sharedLimiter.reset(IP_KEY);
    }

    @Test
    @DisplayName("같은 IP에서 분당 60번을 넘으면 429다")
    void exchange_OverIpLimit_TooManyRequests() throws Exception {
        for (int i = 0; i < AppRequestLimiter.MAX_PER_IP; i++) {
            mockMvc.perform(
                            post("/api/v1/auth/app/exchange")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"code\":\"none\",\"codeVerifier\":\"x\"}"))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(
                        post("/api/v1/auth/app/exchange")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"code\":\"none\",\"codeVerifier\":\"x\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_030"));
    }
}
