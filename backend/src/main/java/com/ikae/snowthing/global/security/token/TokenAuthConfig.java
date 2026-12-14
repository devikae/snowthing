package com.ikae.snowthing.global.security.token;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(TokenAuthProperties.class)
public class TokenAuthConfig {

    /**
     * IKA-139로 세션과 로그인 유지 쿠키가 없어져 토큰이 유일한 로그인 수단이다. 플래그를 끄면 아무도 로그인할 수 없으므로 조용히 뜨지 않고 기동을 막는다.
     * 되돌리려면 플래그가 아니라 이 PR을 되돌린다.
     */
    public TokenAuthConfig(TokenAuthProperties properties) {
        requireEnabled(properties);
    }

    static void requireEnabled(TokenAuthProperties properties) {
        if (!properties.enabled()) {
            throw new IllegalStateException(
                    "snowthing.auth.token.enabled=false는 지원하지 않는다. 세션 로그인이 없어 토큰을 끄면 로그인할 수 없다(IKA-139).");
        }
    }
}
