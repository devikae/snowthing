package com.ikae.snowthing.domain.resortreport.dto;

import java.time.OffsetDateTime;
import java.time.ZoneId;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.resortreport.entity.ResortReport;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ResortReportResponse {

    private final Long reportId;
    private final Long resortId;
    private final String resortName;
    private final String resortCode;
    private final String authorNickname;
    // 전신 카드 팝업용 작성자 공개 ID
    private final String authorPublicId;
    private final String content;
    private final OffsetDateTime createdAt;
    private final boolean canDelete;

    public static ResortReportResponse from(ResortReport report, boolean canDelete) {
        return ResortReportResponse.builder()
                .reportId(report.getId())
                .resortId(report.getResort().getId())
                .resortName(report.getResort().getName())
                .resortCode(report.getResort().getCode())
                .authorNickname(
                        report.getAuthor().isWithdrawn()
                                ? Member.WITHDRAWN_NICKNAME
                                : report.getAuthor().getNickname())
                // 전신 카드 팝업용. 탈퇴한 회원은 카드를 열 수 없게 비운다.
                .authorPublicId(
                        report.getAuthor().isWithdrawn() ? null : report.getAuthor().getPublicId())
                .content(report.getContent())
                .createdAt(report.getCreatedAt().atZone(ZoneId.of("Asia/Seoul")).toOffsetDateTime())
                .canDelete(canDelete)
                .build();
    }
}
