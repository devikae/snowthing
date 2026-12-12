package com.ikae.snowthing.domain.push.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 앱이 Expo에서 받은 푸시 토큰을 등록한다. platform은 ios 또는 android, appVersion은 선택이다. */
public record AppPushDeviceRequest(
        @NotBlank @Size(max = 255) String token,
        @NotBlank @Pattern(regexp = "ios|android") String platform,
        @Size(max = 32) String appVersion) {}
