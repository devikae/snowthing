package com.ikae.snowthing.domain.resortweather.forecast;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ikae.snowthing.domain.resortweather.source.WeatherFetchException;

/**
 * 실제 SecurityConfig로 주간 예보 API가 비로그인에 열려 있는지 본다. 외부 호출은 막고 실패로 돌린다. 테스트 DB에 좌표가 있는 리조트가 있으면 204,
 * 없으면 외부 호출 없이 빈 목록 200이라 2xx만 확인한다.
 */
@SpringBootTest(
        properties = {
            "spring.datasource.hikari.maximum-pool-size=2",
            // 클래스가 끝나면 컨텍스트를 닫는다. create-drop이면 닫힐 때 공유 테스트 스키마를 지워 다른 컨텍스트가 깨진다.
            "spring.jpa.hibernate.ddl-auto=update"
        })
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WeeklyWeatherApiAccessTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private OpenMeteoForecastClient client;

    @Test
    @DisplayName("비로그인으로 호출하면 401이 아니라 2xx")
    void anonymousCallIsAllowed() throws Exception {
        when(client.fetch(anyList())).thenThrow(new WeatherFetchException("외부 호출 실패"));

        mockMvc.perform(get("/api/v1/public/weekly-weather")).andExpect(status().is2xxSuccessful());
    }
}
