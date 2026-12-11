package com.ikae.snowthing.domain.resortweather.forecast;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.resortweather.source.ResortLocation;
import com.ikae.snowthing.domain.resortweather.source.WeatherFetchException;
import com.ikae.snowthing.domain.resortweather.source.WeatherHttpClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Open-Meteo 일별 예보. 리조트마다 베이스와 정상 두 지점을 한 요청에 담는다. 지점마다 {@code elevation}을 넘겨 기온을 그 고도로 보정받는다. 무료
 * API는 비상업 용도만 허용하고 CC BY 4.0 출처 표기가 필요하다(docs/conception/042_main_weekly_weather).
 */
@Component
public class OpenMeteoForecastClient {

    static final String ENDPOINT = "https://api.open-meteo.com/v1/forecast";

    /** 자정 직후 캐시에서 오늘이 빠져도 7일을 채우도록 하루 더 받는다. */
    static final int FORECAST_DAYS = 8;

    private static final String DAILY =
            "weather_code,temperature_2m_max,temperature_2m_min,snowfall_sum,"
                    + "precipitation_probability_max,sunrise,sunset";

    private static final String CURRENT = "relative_humidity_2m";

    private final WeatherHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OpenMeteoForecastClient(WeatherHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    /** 리조트 코드별 지금 습도와 날짜순 예보. 실패하면 {@link WeatherFetchException}. */
    public Map<String, LocationForecast> fetch(List<ResortLocation> locations) {
        return parse(httpClient.get(uri(locations)), locations);
    }

    static URI uri(List<ResortLocation> locations) {
        List<ResortLocation.Point> points = points(locations);
        return URI.create(
                ENDPOINT
                        + "?latitude="
                        + join(points, point -> String.valueOf(point.latitude()))
                        + "&longitude="
                        + join(points, point -> String.valueOf(point.longitude()))
                        + "&elevation="
                        + join(points, point -> String.valueOf(point.elevation()))
                        + "&daily="
                        + DAILY
                        + "&current="
                        + CURRENT
                        + "&timezone="
                        + URLEncoder.encode("Asia/Seoul", StandardCharsets.UTF_8)
                        + "&forecast_days="
                        + FORECAST_DAYS);
    }

    /** 응답 배열은 요청한 지점 순서(리조트마다 베이스, 정상)를 그대로 따른다. */
    Map<String, LocationForecast> parse(byte[] body, List<ResortLocation> locations) {
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (RuntimeException exception) {
            throw new WeatherFetchException("Open-Meteo 응답이 JSON이 아닙니다.");
        }
        if (root.path("error").asBoolean(false)) {
            throw new WeatherFetchException("Open-Meteo 오류: " + root.path("reason").asText(""));
        }
        if (!root.isArray() || root.size() != locations.size() * 2) {
            throw new WeatherFetchException("Open-Meteo 응답 지점 수가 요청과 다릅니다.");
        }
        Map<String, LocationForecast> result = new LinkedHashMap<>();
        for (int i = 0; i < locations.size(); i++) {
            JsonNode basePoint = root.get(i * 2);
            JsonNode base = basePoint.path("daily");
            JsonNode summit = root.get(i * 2 + 1).path("daily");
            result.put(
                    locations.get(i).code(),
                    new LocationForecast(
                            integer(basePoint.path("current").path(CURRENT)), days(base, summit)));
        }
        return result;
    }

    private static List<DailyForecast> days(JsonNode base, JsonNode summit) {
        JsonNode dates = base.path("time");
        if (!dates.isArray() || dates.isEmpty()) {
            throw new WeatherFetchException("Open-Meteo 응답에 날짜가 없습니다.");
        }
        List<DailyForecast> days = new ArrayList<>();
        for (int j = 0; j < dates.size(); j++) {
            days.add(
                    new DailyForecast(
                            LocalDate.parse(dates.get(j).asText()),
                            integer(base.path("weather_code").path(j)),
                            integer(base.path("precipitation_probability_max").path(j)),
                            temperature(base, j),
                            temperature(summit, j),
                            number(summit.path("snowfall_sum").path(j)),
                            dateTime(base.path("sunrise").path(j)),
                            dateTime(base.path("sunset").path(j))));
        }
        return days;
    }

    private static DailyForecast.Temperature temperature(JsonNode daily, int index) {
        return new DailyForecast.Temperature(
                number(daily.path("temperature_2m_min").path(index)),
                number(daily.path("temperature_2m_max").path(index)));
    }

    private static Double number(JsonNode node) {
        return node.isNumber() ? node.doubleValue() : null;
    }

    /** "2026-12-11T07:27"처럼 timezone(Asia/Seoul) 기준 시각이 온다. 비었거나 모양이 다르면 null. */
    private static LocalDateTime dateTime(JsonNode node) {
        if (!node.isString()) {
            return null;
        }
        try {
            return LocalDateTime.parse(node.asText());
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private static Integer integer(JsonNode node) {
        return node.isNumber() ? node.intValue() : null;
    }

    private static List<ResortLocation.Point> points(List<ResortLocation> locations) {
        List<ResortLocation.Point> points = new ArrayList<>();
        for (ResortLocation location : locations) {
            points.add(location.base());
            points.add(location.summit());
        }
        return points;
    }

    private static String join(
            List<ResortLocation.Point> points, Function<ResortLocation.Point, String> value) {
        return points.stream().map(value).collect(Collectors.joining(","));
    }
}
