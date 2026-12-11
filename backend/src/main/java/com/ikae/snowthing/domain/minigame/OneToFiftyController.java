package com.ikae.snowthing.domain.minigame;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.global.security.ContentWriteRateLimiter;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

/** 링크로만 여는 1to50 게임. 비회원도 쓰므로 /api/v1/public 아래에 두고 IP로 횟수를 묶는다. */
@RestController
@RequestMapping("/api/v1/public/one-to-fifty/records")
@RequiredArgsConstructor
public class OneToFiftyController {

    private final OneToFiftyService service;
    private final ContentWriteRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    @GetMapping
    public ResponseEntity<OneToFiftyRecordResponse> ranking() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.ranking());
    }

    @PostMapping
    public ResponseEntity<OneToFiftyRecordResponse> save(
            @Valid @RequestBody OneToFiftyRecordRequest request, HttpServletRequest httpRequest) {
        rateLimiter.check(
                null,
                clientIpResolver.resolve(httpRequest),
                ContentWriteRateLimiter.Action.ONE_TO_FIFTY_RECORD);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.save(request));
    }
}
