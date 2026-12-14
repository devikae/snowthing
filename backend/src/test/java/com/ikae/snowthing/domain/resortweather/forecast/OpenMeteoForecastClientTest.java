package com.ikae.snowthing.domain.resortweather.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.ikae.snowthing.domain.resortweather.source.ResortLocation;
import com.ikae.snowthing.domain.resortweather.source.WeatherFetchException;

import tools.jackson.databind.ObjectMapper;

/** 픽스처는 2026-12-11에 받은 실제 응답이다. 하이원(베이스 650m, 정상 1340m), 모나용평(750m, 1458m) 순서로 요청했다. */
class OpenMeteoForecastClientTest {

    private static final List<ResortLocation> LOCATIONS =
            List.of(
                    new ResortLocation(
                            "HIGH1",
                            new ResortLocation.Point(37.2040383, 128.8388351, 650),
                            new ResortLocation.Point(37.19, 128.83, 1340)),
                    new ResortLocation(
                            "YONGPYONG",
                            new ResortLocation.Point(37.6457553, 128.6805217, 750),
                            new ResortLocation.Point(37.63, 128.70, 1458)));

    private final OpenMeteoForecastClient client =
            new OpenMeteoForecastClient(null, new ObjectMapper());

    @Test
    @DisplayName("지점 순서대로 리조트별 베이스와 정상 기온, 정상 강설량, 베이스 일출과 일몰, 지금 습도를 읽는다")
    void parsesBaseAndSummitPerResort() throws IOException {
        Map<String, LocationForecast> result =
                client.parse(fixture("open-meteo-daily.json"), LOCATIONS);

        assertThat(result).containsOnlyKeys("HIGH1", "YONGPYONG");
        // 습도는 베이스 지점의 지금 값이다(정상 값이 아니다).
        assertThat(result.get("HIGH1").humidity()).isEqualTo(91);
        assertThat(result.get("YONGPYONG").humidity()).isEqualTo(93);
        List<DailyForecast> high1 = result.get("HIGH1").days();
        assertThat(high1).hasSize(OpenMeteoForecastClient.FORECAST_DAYS);
        DailyForecast first = high1.getFirst();
        assertThat(first.date()).isEqualTo(LocalDate.of(2026, 12, 11));
        assertThat(first.weatherCode()).isEqualTo(3);
        assertThat(first.base().min()).isEqualTo(-1.3);
        assertThat(first.base().max()).isEqualTo(3.8);
        assertThat(first.summit().min()).isEqualTo(-5.8);
        assertThat(first.summit().max()).isEqualTo(-0.7);
        assertThat(first.sunrise()).isEqualTo(LocalDateTime.of(2026, 12, 11, 7, 27));
        assertThat(first.sunset()).isEqualTo(LocalDateTime.of(2026, 12, 11, 17, 7));
        // 강설량은 베이스(2.31)가 아니라 정상 값이다.
        assertThat(high1.get(3).snowfallCm()).isEqualTo(10.57);
        assertThat(result.get("YONGPYONG").days().get(3).snowfallCm()).isEqualTo(21.77);
    }

    @Test
    @DisplayName("응답 지점 수가 요청과 다르면 실패로 본다")
    void rejectsMismatchedPointCount() throws IOException {
        byte[] body = fixture("open-meteo-daily.json");

        assertThatThrownBy(() -> client.parse(body, LOCATIONS.subList(0, 1)))
                .isInstanceOf(WeatherFetchException.class);
    }

    @Test
    @DisplayName("Open-Meteo 오류 응답은 이유를 담아 실패로 본다")
    void rejectsErrorResponse() {
        byte[] body =
                "{\"error\":true,\"reason\":\"Parameter 'daily' is invalid\"}"
                        .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> client.parse(body, LOCATIONS))
                .isInstanceOf(WeatherFetchException.class)
                .hasMessageContaining("daily");
    }

    @Test
    @DisplayName("값이 null인 날과 지금 값이 없는 응답은 비워 둔다")
    void keepsNullValues() {
        String point =
                "{\"daily\":{\"time\":[\"2026-12-11\"],\"weather_code\":[null],"
                        + "\"temperature_2m_max\":[null],\"temperature_2m_min\":[-1.0],"
                        + "\"snowfall_sum\":[null],\"precipitation_probability_max\":[null]}}";
        byte[] body = ("[" + point + "," + point + "]").getBytes(StandardCharsets.UTF_8);

        LocationForecast forecast = client.parse(body, LOCATIONS.subList(0, 1)).get("HIGH1");
        DailyForecast day = forecast.days().getFirst();

        assertThat(day.weatherCode()).isNull();
        assertThat(day.base().max()).isNull();
        assertThat(day.base().min()).isEqualTo(-1.0);
        assertThat(day.snowfallCm()).isNull();
        assertThat(day.sunrise()).isNull();
        assertThat(forecast.humidity()).isNull();
    }

    @Test
    @DisplayName("요청 주소에 리조트마다 베이스, 정상 순서로 좌표와 고도를 넣는다")
    void buildsUriWithPointsInOrder() {
        String uri = OpenMeteoForecastClient.uri(LOCATIONS).toString();

        assertThat(uri)
                .startsWith(OpenMeteoForecastClient.ENDPOINT)
                .contains("latitude=37.2040383,37.19,37.6457553,37.63")
                .contains("elevation=650,1340,750,1458")
                .contains("daily=weather_code,")
                .contains(",sunrise,sunset")
                .contains("current=relative_humidity_2m")
                .contains("timezone=Asia%2FSeoul")
                .contains("forecast_days=8");
    }

    private static byte[] fixture(String name) throws IOException {
        try (InputStream input =
                new ClassPathResource("fixtures/weather/" + name).getInputStream()) {
            return input.readAllBytes();
        }
    }
}
