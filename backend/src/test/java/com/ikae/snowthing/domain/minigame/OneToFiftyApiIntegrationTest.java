package com.ikae.snowthing.domain.minigame;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 비회원 기록 저장, 오늘 기록만 순위에 넣기, 입력 검증을 실제 보안 필터 체인으로 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
class OneToFiftyApiIntegrationTest {

    private static final String URL = "/api/v1/public/one-to-fifty/records";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OneToFiftyRecordRepository repository;
    @Autowired OneToFiftyService service;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM one_to_fifty_record");
    }

    @Test
    void 비회원이_기록을_남기면_오늘_순위와_내_순위를_받는다() throws Exception {
        save("눈사람", 21_000).andExpect(status().isOk()).andExpect(jsonPath("$.rank").value(1));
        save("보더", 18_500)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rank").value(1))
                .andExpect(jsonPath("$.records[0].name").value("보더"))
                .andExpect(jsonPath("$.records[0].timeMs").value(18_500))
                .andExpect(jsonPath("$.records[1].name").value("눈사람"));

        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rank").doesNotExist())
                .andExpect(jsonPath("$.records.length()").value(2));
    }

    @Test
    void 어제_기록은_순위에_없고_정리할_때_지운다() throws Exception {
        repository.save(new OneToFiftyRecord("어제왕", 9_000, LocalDateTime.now().minusDays(2)));

        mvc.perform(get(URL)).andExpect(jsonPath("$.records.length()").value(0));
        service.deleteOld();
        assertThat(repository.count()).isZero();
    }

    @Test
    void 이름과_기록이_올바르지_않으면_받지_않는다() throws Exception {
        save("a", 20_000).andExpect(status().isBadRequest());
        save("관리자님", 20_000).andExpect(status().isBadRequest());
        save("눈사람", 1_000).andExpect(status().isBadRequest());
        save("ㅅㅂ", 20_000).andExpect(status().isBadRequest());
    }

    @Test
    void 한글_자음과_모음만_쓴_이름도_받는다() throws Exception {
        save("ㅋㅋ", 20_000).andExpect(status().isOk());
        save("ㅠㅠ보더", 21_000).andExpect(status().isOk());
    }

    private ResultActions save(String name, int timeMs) throws Exception {
        return mvc.perform(
                post(URL)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"timeMs\":" + timeMs + "}"));
    }
}
