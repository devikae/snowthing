package com.ikae.snowthing.domain.aianswer.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.resortweather.dto.ResortWeatherResponse;
import com.ikae.snowthing.domain.resortweather.forecast.DailyForecast;
import com.ikae.snowthing.domain.resortweather.forecast.ResortForecast;
import com.ikae.snowthing.domain.resortweather.forecast.WeeklyWeatherResponse;
import com.ikae.snowthing.domain.resortweather.forecast.WeeklyWeatherService;
import com.ikae.snowthing.domain.resortweather.service.ResortWeatherService;
import com.ikae.snowthing.domain.search.semantic.QueryNormalizer;
import com.ikae.snowthing.domain.slopestatus.dto.SlopeStatusBoardResponse.ResortSlopes;
import com.ikae.snowthing.domain.slopestatus.dto.SlopeStatusBoardResponse.Slope;
import com.ikae.snowthing.domain.slopestatus.service.SlopeStatusQueryService;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;

/**
 * 날씨와 슬로프 질문에 쓸 근거. 글이 아니라 눈팅이 이미 모아 둔 공개 값을 문장으로 바꾼다.
 *
 * <p>값이 바뀌면 문장이 바뀌고 해시도 달라진다. 그래서 글과 똑같이, 저장된 답변을 꺼낼 때 해시만 비교하면 옛 날씨로 답하지 않는다.
 *
 * <p>기온과 예보는 저장된 값이 없으면 외부 사이트를 부른다. 요청 스레드에서는 저장된 값만 읽고({@link Lookup#STORED}), 외부를 기다리는 일은 AI 전용
 * 스레드에서만 한다({@link Lookup#MAY_FETCH}).
 */
@Component
@RequiredArgsConstructor
class LiveResortEvidence {

    static final String ID_PREFIX = "LIVE:";

    enum Lookup {
        STORED,
        MAY_FETCH
    }

    private enum Topic {
        WEATHER,
        FORECAST,
        SLOPE
    }

    private record Target(Topic topic, String resortCode) {
        String id() {
            return ID_PREFIX + topic + ":" + resortCode;
        }
    }

    private static final int MAX_RESORTS = 2;
    private static final int FORECAST_DAYS = 4;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("M월 d일 HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일");

    private static final List<String> WEATHER_WORDS = List.of("날씨", "기온", "온도", "추워", "춥");
    private static final List<String> FORECAST_WORDS =
            List.of("예보", "내일", "모레", "주말", "강설", "눈 와", "눈 올", "눈 오", "눈와", "눈오");
    private static final List<String> SLOPE_WORDS = List.of("슬로프", "코스");
    private static final List<String> OPEN_WORDS =
            List.of("열", "연 곳", "오픈", "운영", "개장", "닫", "몇 개", "현황");

    /** 회원이 부르는 이름. 앞에 있는 것이 답에 쓰는 이름이다. */
    private static final Map<String, List<String>> NAMES = names();

    private final ResortWeatherService weather;
    private final WeeklyWeatherService forecast;
    private final SlopeStatusQueryService slopes;

    static boolean isLive(String evidenceId) {
        return evidenceId.startsWith(ID_PREFIX);
    }

    /** 리조트를 말하고 날씨나 슬로프를 물었거나, 리조트 없이 지금 어디가 열었는지 물었는지. */
    boolean asks(String question) {
        return !targets(question).isEmpty();
    }

    List<AnswerEvidence> find(String question, Lookup lookup) {
        List<AnswerEvidence> found = new ArrayList<>();
        for (Target target : targets(question)) {
            read(target, lookup).ifPresent(found::add);
        }
        return found;
    }

    /** 저장된 값으로 다시 만든 근거. 외부를 부르지 않는다. */
    Optional<AnswerEvidence> current(String evidenceId) {
        String[] parts = evidenceId.split(":");
        if (parts.length != 3) {
            return Optional.empty();
        }
        return read(new Target(Topic.valueOf(parts[1]), parts[2]), Lookup.STORED);
    }

    private static List<Target> targets(String question) {
        List<String> resorts =
                NAMES.entrySet().stream()
                        .filter(entry -> containsAny(question, entry.getValue()))
                        .map(Map.Entry::getKey)
                        .limit(MAX_RESORTS)
                        .toList();
        boolean asksForecast = containsAny(question, FORECAST_WORDS);
        boolean asksWeather = containsAny(question, WEATHER_WORDS);
        boolean asksOpen = containsAny(question, OPEN_WORDS);
        boolean asksSlope = containsAny(question, SLOPE_WORDS);

        List<Target> targets = new ArrayList<>();
        for (String code : resorts) {
            if (asksWeather) {
                targets.add(new Target(Topic.WEATHER, code));
            }
            if (asksWeather || asksForecast) {
                targets.add(new Target(Topic.FORECAST, code));
            }
            if (asksSlope || (asksOpen && !asksWeather)) {
                targets.add(new Target(Topic.SLOPE, code));
            }
        }
        if (resorts.isEmpty() && question.contains("슬로프") && asksOpen) {
            targets.add(new Target(Topic.SLOPE, "ALL"));
        }
        return targets;
    }

    private Optional<AnswerEvidence> read(Target target, Lookup lookup) {
        try {
            return switch (target.topic()) {
                case WEATHER -> weather(target, lookup);
                case FORECAST -> forecast(target, lookup);
                case SLOPE -> slope(target);
            };
        } catch (CustomException inactiveResort) {
            return Optional.empty();
        }
    }

    private Optional<AnswerEvidence> weather(Target target, Lookup lookup) {
        String code = target.resortCode();
        Optional<ResortWeatherResponse> found =
                lookup == Lookup.STORED ? weather.getStoredWeather(code) : weather.getWeather(code);
        return found.map(
                now ->
                        evidence(
                                target,
                                name(code) + " 현재 날씨",
                                "/resort-cam",
                                "%s 기온 %s도%s (%s 관측)"
                                        .formatted(
                                                name(code),
                                                number(now.temperature()),
                                                now.sky() == null ? "" : ", " + now.sky(),
                                                time(now.observedAt()))));
    }

    private Optional<AnswerEvidence> forecast(Target target, Lookup lookup) {
        Optional<WeeklyWeatherResponse> found =
                lookup == Lookup.STORED
                        ? forecast.getStoredWeeklyWeather()
                        : forecast.getWeeklyWeather();
        return found.flatMap(
                week ->
                        week.resorts().stream()
                                .filter(resort -> resort.resortCode().equals(target.resortCode()))
                                .filter(resort -> !resort.days().isEmpty())
                                .findFirst()
                                .map(
                                        resort ->
                                                evidence(
                                                        target,
                                                        name(resort.resortCode()) + " 예보",
                                                        "/resort-cam",
                                                        forecastText(resort))));
    }

    private static String forecastText(ResortForecast resort) {
        LocalDate today = resort.days().getFirst().date();
        return name(resort.resortCode())
                + " 예보. "
                + resort.days().stream()
                        .limit(FORECAST_DAYS)
                        .map(day -> dayText(today, day))
                        .collect(Collectors.joining(" / "));
    }

    private static String dayText(LocalDate first, DailyForecast day) {
        StringBuilder text = new StringBuilder(DAY.format(day.date()));
        if (day.date().equals(first)) {
            text.append("(오늘)");
        } else if (day.date().equals(first.plusDays(1))) {
            text.append("(내일)");
        } else {
            text.append('(')
                    .append("월화수목금토일".charAt(day.date().getDayOfWeek().getValue() - 1))
                    .append("요일)");
        }
        text.append(' ').append(sky(day.weatherCode()));
        if (day.base() != null && day.base().min() != null && day.base().max() != null) {
            text.append(", 베이스 %.0f~%.0f도".formatted(day.base().min(), day.base().max()));
        }
        if (day.snowfallCm() != null) {
            text.append(", 강설 %.1fcm".formatted(day.snowfallCm()));
        }
        if (day.precipitationProbability() != null) {
            text.append(", 강수확률 ").append(day.precipitationProbability()).append('%');
        }
        return text.toString();
    }

    private Optional<AnswerEvidence> slope(Target target) {
        List<ResortSlopes> collected =
                slopes.getBoard().resorts().stream()
                        .filter(resort -> resort.collectedAt() != null)
                        .toList();
        if (target.resortCode().equals("ALL")) {
            if (collected.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(
                    evidence(
                            target,
                            "스키장별 슬로프 운영 현황",
                            "/slopes",
                            collected.stream()
                                    .map(LiveResortEvidence::summary)
                                    .collect(Collectors.joining(" / "))));
        }
        return collected.stream()
                .filter(resort -> resort.resortCode().equals(target.resortCode()))
                .findFirst()
                .map(
                        resort ->
                                evidence(
                                        target,
                                        name(resort.resortCode()) + " 슬로프 운영 현황",
                                        "/slopes",
                                        summary(resort)
                                                + list(". 운영 중: ", resort, Slope::open)
                                                + list(". 닫힘: ", resort, slope -> !slope.open())));
    }

    private static String summary(ResortSlopes resort) {
        return "%s 슬로프 %d개 중 %d개 운영 (%s 기준%s)"
                .formatted(
                        name(resort.resortCode()),
                        resort.totalSlopeCount(),
                        resort.openSlopeCount(),
                        time(resort.collectedAt()),
                        resort.stale() ? ", 최근 갱신 실패" : "");
    }

    private static String list(String label, ResortSlopes resort, Predicate<Slope> filter) {
        String names =
                resort.slopes().stream()
                        .filter(filter)
                        .map(Slope::name)
                        .collect(Collectors.joining(", "));
        return names.isEmpty() ? "" : label + names;
    }

    private static AnswerEvidence evidence(Target target, String title, String url, String text) {
        return new AnswerEvidence(target.id(), QueryNormalizer.sha256(text), title, url, text);
    }

    private static String name(String resortCode) {
        return NAMES.getOrDefault(resortCode, List.of(resortCode)).getFirst();
    }

    private static String number(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String time(OffsetDateTime value) {
        return value == null ? "시각 모름" : TIME.format(value);
    }

    /** WMO 날씨 코드. */
    private static String sky(Integer code) {
        if (code == null) {
            return "날씨 모름";
        }
        return switch (code) {
            case 0 -> "맑음";
            case 1, 2 -> "구름 조금";
            case 3 -> "흐림";
            case 45, 48 -> "안개";
            case 71, 73, 75, 77, 85, 86 -> "눈";
            case 95, 96, 99 -> "뇌우";
            default -> "비";
        };
    }

    private static boolean containsAny(String text, List<String> words) {
        return words.stream().anyMatch(text::contains);
    }

    private static Map<String, List<String>> names() {
        Map<String, List<String>> names = new LinkedHashMap<>();
        names.put("HIGH1", List.of("하이원"));
        names.put("YONGPYONG", List.of("용평"));
        names.put("PHOENIX", List.of("휘닉스", "휘팍"));
        names.put("VIVALDI", List.of("비발디"));
        names.put("WELLI_HILLI", List.of("웰리힐리", "웰팍"));
        names.put("KONJIAM", List.of("곤지암"));
        names.put("JISAN", List.of("지산"));
        names.put("MUJU", List.of("무주", "덕유산"));
        names.put("EDEN_VALLEY", List.of("에덴밸리", "에덴벨리"));
        names.put("ELYSIAN", List.of("엘리시안", "강촌"));
        names.put("ALPENSIA", List.of("알펜시아"));
        names.put("OAK_VALLEY", List.of("오크밸리"));
        names.put("O2_RESORT", List.of("오투"));
        return names;
    }
}
