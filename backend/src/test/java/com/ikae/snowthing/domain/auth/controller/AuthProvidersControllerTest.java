package com.ikae.snowthing.domain.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.ikae.snowthing.domain.auth.app.AppTokenService;
import com.ikae.snowthing.domain.auth.apple.AppleClient;
import com.ikae.snowthing.domain.auth.oauth2.OAuth2ExternalClient;

class AuthProvidersControllerTest {

    @Test
    @DisplayName("Apple 키가 있어도 토큰 인증이 꺼져 있으면 네이티브 Apple은 꺼짐으로 알린다")
    void nativeApple_RequiresTokenAuth() {
        AppleClient apple = mock(AppleClient.class);
        AppTokenService tokens = mock(AppTokenService.class);
        given(apple.isNativeConfigured()).willReturn(true);
        given(tokens.isAvailable()).willReturn(false);

        var body =
                new AuthProvidersController(mock(OAuth2ExternalClient.class), apple, tokens)
                        .providers()
                        .getBody();

        assertThat(body.nativeApple()).isFalse();
    }
}
