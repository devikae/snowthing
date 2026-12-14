package com.ikae.snowthing.domain.admin.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.admin.dto.SeasonOpeningItem;
import com.ikae.snowthing.domain.admin.dto.SeasonOpeningResponse;
import com.ikae.snowthing.domain.admin.dto.SeasonOpeningUpdateRequest;
import com.ikae.snowthing.domain.admin.dto.WeatherPlacement;
import com.ikae.snowthing.domain.admin.entity.SeasonOpening;
import com.ikae.snowthing.domain.admin.entity.SystemConfig;
import com.ikae.snowthing.domain.admin.log.AdminActionLogger;
import com.ikae.snowthing.domain.admin.log.AdminActionType;
import com.ikae.snowthing.domain.admin.log.AdminTargetType;
import com.ikae.snowthing.domain.admin.repository.SeasonOpeningRepository;
import com.ikae.snowthing.domain.admin.repository.SystemConfigRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 리조트 개장일과 메인 개장 배너 스위치 (IKA-87).
 *
 * <ul>
 *   <li>스위치는 system_config의 {@link #KEY_BANNER_ENABLED} 한 줄에 둔다. 줄이 없으면 켜진 것으로 본다. 예전 상수 배너는 늘 보였다.
 *   <li>개장 후 표시 스위치는 {@link #KEY_SHOW_AFTER_OPENING} 한 줄에 둔다. 줄이 없으면 꺼진 것으로 본다. 켜면 개장한 리조트를 "개장
 *       D+N"으로 배너에 남긴다.
 *   <li>메인 주간 날씨 자리는 {@link #KEY_WEATHER_PLACEMENT} 한 줄에 둔다(IKA-144). 줄이 없거나 모르는 값이면 상단(TOP)이다.
 *       마이그레이션 없이 관리자가 처음 저장할 때 줄을 만든다.
 *   <li>조회는 캐시 없이 DB에서 읽는다. 줄 수가 리조트 수(10개 안팎)라 가볍고, 관리자가 바꾼 값이 새로고침에 바로 보여야 한다.
 *   <li>저장은 목록 전체를 한 번에 받는다. 화면이 순서를 맞바꾸므로 한 줄씩 저장하면 중간에 순서가 겹친다.
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeasonOpeningService {

    public static final String KEY_BANNER_ENABLED = "SEASON_OPENING_BANNER_ENABLED";
    public static final String KEY_BANNER_TITLE = "SEASON_OPENING_BANNER_TITLE";
    public static final String KEY_SHOW_AFTER_OPENING = "SEASON_OPENING_SHOW_AFTER_OPENING";
    public static final String KEY_WEATHER_PLACEMENT = "MAIN_WEEKLY_WEATHER_PLACEMENT";
    public static final String DEFAULT_BANNER_TITLE = "개장까지";
    static final String TARGET_ID = "ALL";
    private static final LocalDate MIN_DATE = LocalDate.of(2020, 1, 1);
    private static final LocalDate MAX_DATE = LocalDate.of(2100, 12, 31);
    private static final Comparator<SeasonOpening> BANNER_ORDER =
            Comparator.comparingInt(SeasonOpening::getBannerOrder)
                    .thenComparing(
                            SeasonOpening::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final SeasonOpeningRepository repository;
    private final SystemConfigRepository configRepository;
    private final AdminActionLogger actionLogger;

    @Transactional(readOnly = true)
    public SeasonOpeningResponse getSeasonOpenings() {
        return response(repository.findAllByOrderByBannerOrderAscIdAsc());
    }

    @Transactional
    public SeasonOpeningResponse update(SeasonOpeningUpdateRequest request, String updatedBy) {
        List<SeasonOpening> saved =
                new ArrayList<>(repository.findAllForUpdateByOrderByBannerOrderAscIdAsc());
        validate(request, saved);

        Map<String, SeasonOpening> byCode =
                saved.stream()
                        .collect(
                                Collectors.toMap(
                                        SeasonOpening::getResortCode, Function.identity()));
        List<String> changed = new ArrayList<>();
        for (SeasonOpeningUpdateRequest.Item item : request.resorts()) {
            SeasonOpening opening = byCode.get(item.resortCode());
            if (opening.update(
                    item.openingDate(),
                    item.confirmed(),
                    item.showOnBanner(),
                    item.bannerOrder())) {
                changed.add(item.resortCode());
            }
        }
        boolean switchChanged = updateBannerSwitch(request.bannerEnabled(), updatedBy);
        String title = bannerTitle(request.bannerTitle());
        boolean titleChanged =
                updateConfig(KEY_BANNER_TITLE, title, "STRING", "메인 개장 D-DAY 배너 맨 앞 문구", updatedBy);
        boolean afterOpeningChanged =
                request.showAfterOpening() != null
                        && updateConfig(
                                KEY_SHOW_AFTER_OPENING,
                                String.valueOf(request.showAfterOpening()),
                                "BOOLEAN",
                                "개장한 리조트도 개장 D+N으로 배너에 표시",
                                updatedBy);
        boolean placementChanged =
                request.weatherPlacement() != null
                        && updateConfig(
                                KEY_WEATHER_PLACEMENT,
                                request.weatherPlacement().name(),
                                "STRING",
                                "메인 주간 날씨 자리(TOP, MIDDLE, BOTTOM, HIDDEN)",
                                updatedBy);

        if (switchChanged
                || titleChanged
                || afterOpeningChanged
                || placementChanged
                || !changed.isEmpty()) {
            actionLogger.record(
                    AdminActionType.SEASON_OPENING_UPDATE,
                    AdminTargetType.SEASON_OPENING,
                    TARGET_ID,
                    reason(
                            request.bannerEnabled(),
                            changed,
                            titleChanged ? title : null,
                            afterOpeningChanged ? request.showAfterOpening() : null,
                            placementChanged ? request.weatherPlacement() : null));
        }
        log.info(
                "Season openings updated: bannerEnabled={}, changed={}, by={}",
                request.bannerEnabled(),
                changed,
                updatedBy);
        saved.sort(BANNER_ORDER);
        return response(saved);
    }

    private SeasonOpeningResponse response(List<SeasonOpening> openings) {
        return new SeasonOpeningResponse(
                isBannerEnabled(),
                configRepository
                        .findById(KEY_BANNER_TITLE)
                        .map(SystemConfig::getValue)
                        .orElse(DEFAULT_BANNER_TITLE),
                isShowAfterOpening(),
                weatherPlacement(),
                List.copyOf(openings.stream().map(SeasonOpeningItem::from).toList()));
    }

    private boolean isBannerEnabled() {
        return configRepository
                .findById(KEY_BANNER_ENABLED)
                .map(config -> Boolean.parseBoolean(config.getValue()))
                .orElse(true);
    }

    private boolean isShowAfterOpening() {
        return configRepository
                .findById(KEY_SHOW_AFTER_OPENING)
                .map(config -> Boolean.parseBoolean(config.getValue()))
                .orElse(false);
    }

    /** 저장된 날씨 자리. 줄이 없거나 손으로 넣은 모르는 값이면 상단으로 본다. */
    private WeatherPlacement weatherPlacement() {
        return configRepository
                .findById(KEY_WEATHER_PLACEMENT)
                .map(SystemConfig::getValue)
                .flatMap(
                        value -> {
                            try {
                                return Optional.of(WeatherPlacement.valueOf(value.strip()));
                            } catch (IllegalArgumentException e) {
                                return Optional.empty();
                            }
                        })
                .orElse(WeatherPlacement.TOP);
    }

    /** 앞뒤 공백과 겹친 공백을 정리한다. 비어 있으면 기본 문구다. */
    private static String bannerTitle(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_BANNER_TITLE;
        }
        return raw.strip().replaceAll("\\s+", " ");
    }

    /** 스위치 값이 바뀌었으면 true. 줄이 없으면 만든다. */
    private boolean updateBannerSwitch(boolean enabled, String updatedBy) {
        return updateConfig(
                KEY_BANNER_ENABLED,
                String.valueOf(enabled),
                "BOOLEAN",
                "메인 개장 D-DAY 배너 표시 여부",
                updatedBy);
    }

    /** 설정 한 줄을 저장한다. 값이 바뀌었거나 새로 만들었으면 true. */
    private boolean updateConfig(
            String key, String value, String valueType, String description, String updatedBy) {
        return configRepository
                .findById(key)
                .map(
                        config -> {
                            if (value.equals(config.getValue())) {
                                return false;
                            }
                            config.update(value, updatedBy);
                            return true;
                        })
                .orElseGet(
                        () -> {
                            configRepository.save(
                                    new SystemConfig(
                                            key, value, valueType, description, updatedBy));
                            return true;
                        });
    }

    private static void validate(SeasonOpeningUpdateRequest request, List<SeasonOpening> saved) {
        Set<String> savedCodes =
                saved.stream().map(SeasonOpening::getResortCode).collect(Collectors.toSet());
        Set<String> requestCodes = new HashSet<>();
        Set<Integer> orders = new HashSet<>();
        for (SeasonOpeningUpdateRequest.Item item : request.resorts()) {
            if (!requestCodes.add(item.resortCode())) {
                throw new CustomException(ErrorCode.SEASON_OPENING_RESORT_MISMATCH);
            }
            if (!orders.add(item.bannerOrder())) {
                throw new CustomException(ErrorCode.SEASON_OPENING_ORDER_DUPLICATED);
            }
            LocalDate date = item.openingDate();
            if (date != null && (date.isBefore(MIN_DATE) || date.isAfter(MAX_DATE))) {
                throw new CustomException(ErrorCode.SEASON_OPENING_DATE_OUT_OF_RANGE);
            }
            if (item.showOnBanner() && date == null) {
                throw new CustomException(ErrorCode.SEASON_OPENING_DATE_REQUIRED);
            }
        }
        if (!requestCodes.equals(savedCodes)) {
            throw new CustomException(ErrorCode.SEASON_OPENING_RESORT_MISMATCH);
        }
    }

    private static String reason(
            boolean bannerEnabled,
            List<String> changed,
            String newTitle,
            Boolean newShowAfterOpening,
            WeatherPlacement newPlacement) {
        StringBuilder reason = new StringBuilder(bannerEnabled ? "배너 켬" : "배너 끔");
        if (newTitle != null) {
            reason.append(", 문구 \"").append(newTitle).append('"');
        }
        if (newShowAfterOpening != null) {
            reason.append(newShowAfterOpening ? ", 개장 후 D+N 표시 켬" : ", 개장 후 D+N 표시 끔");
        }
        if (newPlacement != null) {
            reason.append(", 날씨 자리 ").append(placementLabel(newPlacement));
        }
        if (!changed.isEmpty()) {
            reason.append(", 바뀐 리조트 ").append(String.join(", ", changed));
        }
        return reason.toString();
    }

    private static String placementLabel(WeatherPlacement placement) {
        return switch (placement) {
            case TOP -> "상단";
            case MIDDLE -> "중간";
            case BOTTOM -> "하단";
            case HIDDEN -> "숨김";
        };
    }
}
