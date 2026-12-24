package com.ikae.snowthing.domain.auth.apple;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AppleConfigReportTest {

    private static final String REDIRECT =
            "https://snowthing.org/api/v1/auth/oauth2/callback/apple";

    @Test
    @DisplayName("키가 하나도 없으면 일부러 끈 것이라 경고하지 않는다")
    void noKeys() {
        AppleProperties none = new AppleProperties("", "", "", "", REDIRECT, "", null);

        assertThat(AppleConfigReport.lines(none)).isEmpty();
    }

    @Test
    @DisplayName("일부만 넣으면 웹과 네이티브에 빠진 환경변수 이름을 알려 준다")
    void partialKeys() {
        AppleProperties partial = new AppleProperties("", "TEAM", "", "", REDIRECT, "", null);

        assertThat(AppleConfigReport.lines(partial))
                .containsExactly(
                        "Apple 웹 로그인 꺼짐, 빠진 값: SNOWTHING_APPLE_CLIENT_ID,"
                                + " SNOWTHING_APPLE_KEY_ID, SNOWTHING_APPLE_PRIVATE_KEY",
                        "Apple iOS 네이티브 로그인 꺼짐, 빠진 값: SNOWTHING_APPLE_BUNDLE_ID,"
                                + " SNOWTHING_APPLE_KEY_ID, SNOWTHING_APPLE_PRIVATE_KEY");
    }

    @Test
    @DisplayName("네이티브만 켜면 앱 버튼이 맞지 않을 수 있다고 알려 준다")
    void nativeOnly() {
        AppleProperties nativeOnly =
                new AppleProperties("", "TEAM", "KEY", "PEM", REDIRECT, "org.snowthing.app", null);

        assertThat(AppleConfigReport.lines(nativeOnly))
                .containsExactly(
                        "Apple 웹 로그인 꺼짐, 빠진 값: SNOWTHING_APPLE_CLIENT_ID",
                        "Apple 로그인이 웹과 iOS 네이티브 중 한쪽만 켜졌다. 앱은 두 설정을 모두 넣어야 버튼이 맞게 보인다");
    }

    @Test
    @DisplayName("웹과 네이티브를 모두 넣으면 경고가 없다")
    void allKeys() {
        AppleProperties all =
                new AppleProperties(
                        "org.snowthing.web",
                        "TEAM",
                        "KEY",
                        "PEM",
                        REDIRECT,
                        "org.snowthing.app",
                        null);

        assertThat(AppleConfigReport.lines(all)).isEmpty();
    }
}
