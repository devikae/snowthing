package com.ikae.snowthing.domain.resortweather.source;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.resortweather.config.ResortWeatherProperties;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;

/**
 * 리조트 코드별 소스 순서. 공식 사이트가 있으면 먼저 쓰고, 기상청 초단기실황으로 대체한다. 조사 근거는
 * docs/conception/019_resort_weather_dday/01_design.md.
 */
@Slf4j
@Component
public class ResortWeatherSourceRegistry {

    /**
     * 공식 사이트에서 서버가 직접 읽을 수 있는 곳만 둔다. 에덴밸리 공식 JSON은 실황이 아닌 예보값이다. 휘닉스·오크밸리는 브라우저에서 기상청을 호출해 HTML에 값이
     * 없다. 알펜시아는 인증서 루트(OISTE WISeKey Global Root GB CA)가 JDK 신뢰 저장소에 없어 HTTPS 연결이 실패한다. 검증을 끄거나 신뢰
     * 저장소를 바꾸지 않고 기상청을 쓴다.
     */
    private static final Map<String, OfficialPage> OFFICIAL_PAGES =
            Map.of(
                    "HIGH1",
                            new OfficialPage(
                                    "https://bn.weatheri.co.kr/kangwonland/weather3.php",
                                    OfficialWeatherParsers::weatheriXml),
                    "YONGPYONG",
                            new OfficialPage(
                                    "https://hosts.weatheri.co.kr/yongpyong/weatherInfo_if.html",
                                    OfficialWeatherParsers::yongpyongWeatheri),
                    "MUJU",
                            new OfficialPage(
                                    "https://hosts.weatheri.co.kr/muju/weather20_1.php",
                                    OfficialWeatherParsers::mujuWeatheri),
                    "WELLI_HILLI",
                            new OfficialPage(
                                    "https://www.wellihillipark.com/",
                                    OfficialWeatherParsers::welliHilliNuxt),
                    "KONJIAM",
                            new OfficialPage(
                                    "https://www.konjiamresort.co.kr/main.dev",
                                    OfficialWeatherParsers::konjiam),
                    "O2_RESORT",
                            new OfficialPage(
                                    "https://www.o2resort.com/main.xhtml",
                                    OfficialWeatherParsers::o2Resort));

    private final Map<String, List<ResortWeatherSource>> sources;

    public ResortWeatherSourceRegistry(
            WeatherHttpClient httpClient,
            ObjectMapper objectMapper,
            ResortWeatherProperties properties) {
        // 키가 없으면 기상청 소스를 아예 넣지 않는다. 기상청만 쓰는 리조트는 호출 없이 204가 된다.
        String kmaServiceKey = properties.kmaServiceKey();
        boolean kmaEnabled = kmaServiceKey != null && !kmaServiceKey.isBlank();
        if (!kmaEnabled) {
            // 키가 빠지면 대체 소스가 조용히 사라져 공식 사이트 실패가 곧 빈 기온이 된다. 기동 때 한 번 남겨 배포 설정 누락을 알아챈다.
            log.warn(
                    "기상청 서비스 키(SNOWTHING_KMA_SERVICE_KEY)가 없어 기온 대체 소스를 끕니다. 기상청만 쓰는 리조트는 기온을 보여 주지 않습니다.");
        }
        Map<String, List<ResortWeatherSource>> chains = new HashMap<>();
        ResortLocations.all()
                .forEach(
                        (resortCode, location) -> {
                            List<ResortWeatherSource> chain = new ArrayList<>();
                            OfficialPage page = OFFICIAL_PAGES.get(resortCode);
                            if (page != null) {
                                chain.add(
                                        new OfficialWeatherSource(
                                                httpClient, page.uri(), page.parser()));
                            }
                            if (kmaEnabled) {
                                chain.add(
                                        new KmaNowcastSource(
                                                httpClient,
                                                objectMapper,
                                                kmaServiceKey,
                                                KmaGrid.fromLatLon(
                                                        location.base().latitude(),
                                                        location.base().longitude())));
                            }
                            chains.put(resortCode, List.copyOf(chain));
                        });
        this.sources = Map.copyOf(chains);
    }

    /** 등록되지 않은 리조트는 빈 목록이다. */
    public List<ResortWeatherSource> sourcesFor(String resortCode) {
        return sources.getOrDefault(resortCode, List.of());
    }

    private record OfficialPage(String uri, BiFunction<byte[], Instant, WeatherReading> parser) {}
}
