package com.ikae.snowthing.domain.resortreport.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 설질 제보 출처 (086). SNOWTHING은 눈팅 회원이 쓴 제보(웹, 연결 회원의 파트너 쓰기)이고, 나머지는 파트너 앱에서 눈팅 계정을 연결하지 않은 사용자가 쓴
 * 제보다. 파트너 제보는 회원이 없어 화면에 {@link #authorName}을 보인다.
 */
@Getter
@RequiredArgsConstructor
public enum ResortReportSource {
    SNOWTHING(null),
    POWDERS("파우더스 사용자");

    /** 회원이 없는 제보의 작성자 표시. SNOWTHING은 회원 닉네임을 쓰므로 null. */
    private final String authorName;

    public boolean isPartner() {
        return this != SNOWTHING;
    }
}
