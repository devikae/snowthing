package com.ikae.snowthing.domain.resortweather.source;

import java.util.Map;
import java.util.Optional;

/**
 * 리조트별 베이스와 정상 지점(2026-12-11 조사, docs/conception/042_main_weekly_weather).
 *
 * <ul>
 *   <li>베이스 좌표는 리조트 마스터(DataInitializer)와 같은 값이다. 몇 곳은 콘도 쪽이라 실제 베이스보다 높지만, 기온 보정은 좌표가 아니라 고도 값으로
 *       하므로 고도에는 공식 베이스 높이를 넣는다
 *   <li>정상 좌표는 OpenStreetMap의 최고 리프트 하차장이다. 오크밸리는 리프트가 지도에 없어 지형 최고점을 쓴다
 *   <li>고도는 리조트 공식 값(위키백과가 인용한 공식 자료, 기사)을 먼저 쓰고, 없으면 skiresort.info 값을 쓴다. 모든 지점을 Open-Meteo 지형
 *       고도와 대조했다
 * </ul>
 */
public final class ResortLocations {

    private static final Map<String, ResortLocation> LOCATIONS =
            Map.ofEntries(
                    location("PHOENIX", 37.5805715, 128.3224144, 680, 37.57402, 128.31094, 1050),
                    location("VIVALDI", 37.6450833, 127.6820210, 282, 37.63791, 127.69011, 576),
                    location("HIGH1", 37.2040383, 128.8388351, 733, 37.17900, 128.83003, 1376),
                    location("YONGPYONG", 37.6457553, 128.6805217, 770, 37.61191, 128.67188, 1458),
                    location("WELLI_HILLI", 37.4855523, 128.2477908, 573, 37.48038, 128.24375, 896),
                    location("JISAN", 37.2167759, 127.3451839, 100, 37.21155, 127.33972, 304),
                    location("KONJIAM", 37.3369199, 127.2935199, 177, 37.32911, 127.28132, 497),
                    location("MUJU", 35.8909032, 127.7368635, 745, 35.86580, 127.74341, 1520),
                    location("EDEN_VALLEY", 35.4248266, 128.9852354, 550, 35.41974, 128.98228, 750),
                    location("ELYSIAN", 37.8211533, 127.5889848, 90, 37.81489, 127.58309, 263),
                    location("ALPENSIA", 37.6563744, 128.6733956, 775, 37.65026, 128.67357, 970),
                    location("OAK_VALLEY", 37.4031965, 127.8170565, 173, 37.39920, 127.81900, 435),
                    location("O2_RESORT", 37.1775331, 128.9480017, 845, 37.16830, 128.92747, 1420));

    private ResortLocations() {}

    public static Optional<ResortLocation> find(String resortCode) {
        return Optional.ofNullable(LOCATIONS.get(resortCode));
    }

    static Map<String, ResortLocation> all() {
        return LOCATIONS;
    }

    private static Map.Entry<String, ResortLocation> location(
            String code,
            double baseLatitude,
            double baseLongitude,
            int baseElevation,
            double summitLatitude,
            double summitLongitude,
            int summitElevation) {
        return Map.entry(
                code,
                new ResortLocation(
                        code,
                        new ResortLocation.Point(baseLatitude, baseLongitude, baseElevation),
                        new ResortLocation.Point(
                                summitLatitude, summitLongitude, summitElevation)));
    }
}
