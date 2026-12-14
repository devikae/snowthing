package com.ikae.snowthing.domain.auth.controller;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.auth.app.AppTokenService;
import com.ikae.snowthing.domain.auth.apple.AppleClient;
import com.ikae.snowthing.domain.auth.oauth2.OAuth2ExternalClient;
import com.ikae.snowthing.domain.member.entity.SocialProvider;

import lombok.RequiredArgsConstructor;

/**
 * 켜진 소셜 로그인 수단(IKA-150). 웹과 앱이 설정되지 않은 버튼(키가 없는 Apple 등)을 숨기는 데 쓴다. 공개 API다.
 *
 * <p>{@code nativeApple}은 iOS 네이티브 Apple 로그인(번들 ID 설정)이 켜졌는지다. 웹과 안드로이드는 {@code providers}의 APPLE을
 * 본다.
 */
@RestController
@RequiredArgsConstructor
public class AuthProvidersController {

    private final OAuth2ExternalClient oauth2ExternalClient;
    private final AppleClient appleClient;
    private final AppTokenService appTokenService;

    @GetMapping("/api/v1/auth/providers")
    public ResponseEntity<ProvidersResponse> providers() {
        List<SocialProvider> enabled =
                Arrays.stream(SocialProvider.values())
                        .filter(oauth2ExternalClient::isConfigured)
                        .toList();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(
                        new ProvidersResponse(
                                enabled,
                                // 네이티브 로그인은 앱 토큰을 주므로 토큰 인증도 켜져 있어야 한다.
                                appleClient.isNativeConfigured() && appTokenService.isAvailable()));
    }

    public record ProvidersResponse(List<SocialProvider> providers, boolean nativeApple) {}
}
