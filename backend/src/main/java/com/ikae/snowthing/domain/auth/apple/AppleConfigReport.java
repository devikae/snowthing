package com.ikae.snowthing.domain.auth.apple;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 뜰 때 Apple 로그인이 켜졌는지 로그로 남긴다. 키를 일부만 넣으면 Apple 로그인이 조용히 꺼진 채로 떠서, 빠진 환경변수 이름을 알려 준다. 값은 남기지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AppleConfigReport {

    private final AppleProperties properties;

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        for (String line : lines(properties)) {
            log.warn(line);
        }
        if (!properties.anyKeyPresent()) {
            log.info("Apple 로그인 꺼짐: SNOWTHING_APPLE_* 키가 없다");
        }
    }

    /** 경고로 남길 줄. 키가 하나도 없거나 웹과 네이티브가 모두 켜졌으면 비어 있다. */
    static List<String> lines(AppleProperties properties) {
        if (!properties.anyKeyPresent()) {
            return List.of();
        }
        List<String> web = properties.missingWebEnv();
        List<String> nativeMissing = properties.missingNativeEnv();
        List<String> lines = new ArrayList<>();
        if (!web.isEmpty()) {
            lines.add("Apple 웹 로그인 꺼짐, 빠진 값: " + String.join(", ", web));
        }
        if (!nativeMissing.isEmpty()) {
            lines.add("Apple iOS 네이티브 로그인 꺼짐, 빠진 값: " + String.join(", ", nativeMissing));
        }
        if (web.isEmpty() != nativeMissing.isEmpty()) {
            // providers의 APPLE은 웹 설정, nativeApple은 네이티브 설정을 따른다. 한쪽만 켜면 앱 버튼이 안 맞을 수 있다.
            lines.add("Apple 로그인이 웹과 iOS 네이티브 중 한쪽만 켜졌다. 앱은 두 설정을 모두 넣어야 버튼이 맞게 보인다");
        }
        return lines;
    }
}
