package com.ikae.snowthing.domain.resortreport.controller;

import java.time.Duration;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.resortreport.dto.PublicSnowReportResponse;
import com.ikae.snowthing.domain.resortreport.service.ResortReportService;

import lombok.RequiredArgsConstructor;

/**
 * 리조트별 오늘의 설질 공개 조회(IKA-234). 로그인 없이 읽는다(SecurityConfig의 /api/v1/public/**). 파우더스 서버가 부른다.
 *
 * <p>웹의 /api/v1/resort-reports/today와 같은 데이터다. 다른 앱이 쓰기 좋게 리조트 코드로 받고 요약을 붙였다.
 */
@RestController
@RequestMapping("/api/v1/public/resorts/{resortCode}/snow-reports")
@RequiredArgsConstructor
public class PublicResortSnowReportController {

    /** 새 제보가 1분 안에 보이게 한다. 공유 캐시도 허용한다. */
    private static final CacheControl CACHE =
            CacheControl.maxAge(Duration.ofSeconds(60))
                    .cachePublic()
                    .staleWhileRevalidate(Duration.ofSeconds(60));

    private final ResortReportService service;

    @GetMapping
    public ResponseEntity<PublicSnowReportResponse> getToday(
            @PathVariable String resortCode, @RequestParam(defaultValue = "5") int limit) {
        return ResponseEntity.ok()
                .cacheControl(CACHE)
                .body(service.getPublicTodayReports(resortCode, limit));
    }
}
