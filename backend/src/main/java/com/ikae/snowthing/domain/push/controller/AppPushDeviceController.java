package com.ikae.snowthing.domain.push.controller;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.push.dto.AppPushDeviceRequest;
import com.ikae.snowthing.domain.push.service.AppPushDeviceService;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;

/**
 * 앱 푸시 기기 등록(IKA-149). 앱이 Expo 토큰을 받아 웹뷰 브리지로 넘기면 웹이 로그인 상태로 부른다. 모두 로그인 필수이고 비로그인은 보안 설정의 기본
 * 규칙(authenticated)으로 401이다.
 */
@RestController
@RequestMapping("/api/v1/push/devices")
@RequiredArgsConstructor
public class AppPushDeviceController {

    private final AppPushDeviceService appPushDeviceService;

    @PostMapping
    public ResponseEntity<Void> register(
            @Valid @RequestBody AppPushDeviceRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        appPushDeviceService.register(userDetails, request);
        return ResponseEntity.noContent().build();
    }

    /** 토큰의 대괄호는 앱이 URL 인코딩해 보낸다(%5B, %5D). */
    @DeleteMapping("/{token}")
    public ResponseEntity<Void> unregister(
            @PathVariable String token, @AuthenticationPrincipal CustomUserDetails userDetails) {
        appPushDeviceService.unregister(userDetails, token);
        return ResponseEntity.noContent().build();
    }
}
