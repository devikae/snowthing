package com.ikae.snowthing.domain.resortreport.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 파트너 서버가 연결 회원 대신 쓰는 설질 제보(IKA-234).
 *
 * @param snowthingUserId 계정 연결 때 받은 가명 ID
 * @param resortCode 눈팅 리조트 코드. 예: YONGPYONG
 * @param content 1~100자. 웹 제보와 같은 규칙이다
 */
public record PartnerResortReportRequest(
        @NotBlank @Size(max = 64) String snowthingUserId,
        @NotBlank @Size(max = 40) String resortCode,
        @NotBlank(message = "설질 제보 내용을 입력해 주세요.")
                @Size(max = 100, message = "설질 제보 내용은 최대 100자까지 작성할 수 있습니다.")
                String content) {}
