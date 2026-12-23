package com.ikae.snowthing.domain.resortreport.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 파트너 서버가 보내는 설질 제보(IKA-234). 작성자는 둘 중 하나만 준다.
 *
 * @param snowthingUserId 눈팅 계정을 연결한 사용자. 계정 연결 때 받은 가명 ID. 그 회원 이름으로 남는다
 * @param partnerUserKey 연결하지 않은 사용자. 파트너 쪽 사용자 ID의 해시(32~64자, 영문 대소문자, 숫자, -, _). 원래 ID는 보내지 않는다.
 *     "파우더스 사용자"로 남는다
 * @param resortCode 눈팅 리조트 코드. 예: YONGPYONG
 * @param content 1~100자. 웹 제보와 같은 규칙이다
 */
public record PartnerResortReportRequest(
        @Size(max = 64) String snowthingUserId,
        @Pattern(regexp = "^[A-Za-z0-9_-]{32,64}$", message = "partnerUserKey 형식이 올바르지 않습니다.")
                String partnerUserKey,
        @NotBlank @Size(max = 40) String resortCode,
        @NotBlank(message = "설질 제보 내용을 입력해 주세요.")
                @Size(max = 100, message = "설질 제보 내용은 최대 100자까지 작성할 수 있습니다.")
                String content) {

    public boolean isGuest() {
        return snowthingUserId == null || snowthingUserId.isBlank();
    }
}
