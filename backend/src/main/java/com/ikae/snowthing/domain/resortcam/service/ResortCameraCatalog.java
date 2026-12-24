package com.ikae.snowthing.domain.resortcam.service;

import java.time.Duration;

import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.resortcam.dto.ResortCameraListResponse;
import com.ikae.snowthing.global.cache.GlobalCache;

/**
 * 슬로프캠 목록을 전역 캐시에 둔다 (IKA-231). 캠 페이지를 열 때마다 리조트와 카메라 두 표를 읽던 것을 캐시 한 번으로 바꾼다.
 *
 * <p>카메라 목록은 마이그레이션과 기동 초기화로만 바뀌고 고치는 API가 없다. 그래서 바꿀 때 지우지 않고 {@link #TTL}로 맞춘다. 배포 뒤 최대 10분 동안 이전
 * 목록이 보일 수 있다. 바꾸는 화면이 생기면 커밋 뒤에 {@link #evict()}를 부른다.
 *
 * <p>캐시를 확인하는 동안에는 트랜잭션을 열지 않는다. 캐시에 있으면 DB 연결을 쓰지 않는다.
 */
@Component
public class ResortCameraCatalog {

    static final String CACHE_KEY = "resort-cams:v1:active";
    static final Duration TTL = Duration.ofMinutes(10);

    private final ResortCameraQueryService queryService;
    private final GlobalCache cache;

    public ResortCameraCatalog(ResortCameraQueryService queryService, GlobalCache cache) {
        this.queryService = queryService;
        this.cache = cache;
    }

    public ResortCameraListResponse getActiveResortCameras() {
        return cache.getOrLoad(
                CACHE_KEY,
                ResortCameraListResponse.class,
                TTL,
                queryService::getActiveResortCameras);
    }

    public void evict() {
        cache.evict(CACHE_KEY);
    }
}
