package com.ikae.snowthing.domain.operation.controller;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.operation.dto.ResortOperationBoardResponse;
import com.ikae.snowthing.domain.operation.dto.ResortOperationResponse;
import com.ikae.snowthing.domain.operation.service.ResortOperationService;

import lombok.RequiredArgsConstructor;

/**
 * 리프트와 슬로프 운행 상태 공개 조회 (IKA-233). 로그인 없이 읽는다(SecurityConfig의 /api/v1/public/**).
 *
 * <p>리조트 공식 안내를 옮긴 공개 정보라 서비스 키를 두지 않았다. 파우더스 서버도 같은 주소를 부른다.
 */
@RestController
@RequestMapping("/api/v1/public/resort-operations")
@RequiredArgsConstructor
public class PublicResortOperationController {

    /** 관리자가 바꾼 값이 1분 안에 보이게 한다. 공유 캐시도 허용한다. */
    private static final CacheControl CACHE =
            CacheControl.maxAge(Duration.ofSeconds(60))
                    .cachePublic()
                    .staleWhileRevalidate(Duration.ofSeconds(60));

    private final ResortOperationService service;

    @GetMapping
    public ResponseEntity<ResortOperationBoardResponse> getBoard() {
        return ResponseEntity.ok().cacheControl(CACHE).body(service.getBoard());
    }

    @GetMapping("/{resortCode}")
    public ResponseEntity<ResortOperationResponse> getResort(@PathVariable String resortCode) {
        return ResponseEntity.ok().cacheControl(CACHE).body(service.getResort(resortCode, false));
    }
}
