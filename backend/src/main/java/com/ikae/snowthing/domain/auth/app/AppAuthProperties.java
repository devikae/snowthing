package com.ikae.snowthing.domain.auth.app;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 앱 소셜 로그인 설정(IKA-148).
 *
 * @param allowedRedirectUris 로그인을 마친 뒤 보낼 수 있는 앱 주소. 이 목록과 글자 그대로 같은 주소만 받는다. 첫 항목이 기본값이다
 * @param codeTtl 1회용 교환 코드의 수명
 */
@ConfigurationProperties(prefix = "snowthing.auth.app")
public record AppAuthProperties(
        @DefaultValue("snowthing://auth/callback") List<String> allowedRedirectUris,
        @DefaultValue("60s") Duration codeTtl) {

    /** 요청한 주소가 목록에 있으면 그 주소, 비었으면 기본 주소. 목록 밖이면 빈 값이다. */
    public Optional<String> resolveRedirectUri(String requested) {
        if (allowedRedirectUris == null || allowedRedirectUris.isEmpty()) {
            return Optional.empty();
        }
        if (requested == null || requested.isBlank()) {
            return Optional.of(allowedRedirectUris.get(0));
        }
        return allowedRedirectUris.stream().filter(requested::equals).findFirst();
    }
}
