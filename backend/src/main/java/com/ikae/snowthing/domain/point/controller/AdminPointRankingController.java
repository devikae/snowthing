package com.ikae.snowthing.domain.point.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.point.dto.AdminWeeklyRankingResponse;
import com.ikae.snowthing.domain.point.service.AdminPointRankingService;

import lombok.RequiredArgsConstructor;

/**
 * 관리자 주간 포인트 랭킹 (IKA-232). 아직 공개하지 않는다. ROLE_ADMIN 세션이나 READ 범위 관리자 API 토큰으로만 읽는다(SecurityConfig,
 * ApiTokenAuthenticationFilter).
 *
 * <ul>
 *   <li>limit: 기본 20, 1~100 밖이면 가까운 끝값으로 맞춘다.
 *   <li>publicId: 있으면 그 회원의 순위를 member에 넣는다. 없는 회원이면 404.
 *   <li>weekStart: 지난 주 월요일(yyyy-MM-dd). 없으면 이번 주(KST). 월요일이 아니면 400.
 * </ul>
 *
 * <p>포인트 서비스가 답하지 않으면 200으로 available: false를 준다.
 */
@RestController
@RequestMapping("/api/v1/admin/points/rankings")
@RequiredArgsConstructor
public class AdminPointRankingController {

    private final AdminPointRankingService service;

    @GetMapping("/weekly")
    public ResponseEntity<AdminWeeklyRankingResponse> weekly(
            @RequestParam(name = "limit", defaultValue = "20") int limit,
            @RequestParam(name = "publicId", required = false) String publicId,
            @RequestParam(name = "weekStart", required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate weekStart) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.weekly(limit, publicId, weekStart));
    }
}
