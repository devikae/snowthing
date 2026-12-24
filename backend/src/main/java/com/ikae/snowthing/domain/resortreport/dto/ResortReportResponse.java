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

    /** 전신 카드 팝업용 작성자 공개 ID. 탈퇴 회원과 파트너 미연결 사용자는 null. */
    private final String authorPublicId;

    /** SNOWTHING(눈팅 회원) 또는 POWDERS(파우더스 미연결 사용자). */
    private final String source;

    private final String content;
    private final OffsetDateTime createdAt;
    private final boolean canDelete;

    public static ResortReportResponse from(ResortReport report, boolean canDelete) {
        return ResortReportResponse.builder()
                .reportId(report.getId())
                .resortId(report.getResort().getId())
                .resortName(report.getResort().getName())
                .resortCode(report.getResort().getCode())
                .authorNickname(report.authorDisplayName())
                .authorPublicId(cardPublicId(report.getAuthor()))
                .source(report.getSource().name())
                .content(report.getContent())
                .createdAt(report.getCreatedAt().atZone(ZoneId.of("Asia/Seoul")).toOffsetDateTime())
                .canDelete(canDelete)
                .build();
    }

    /** 카드를 열 수 있는 작성자의 공개 ID. 회원이 없거나 탈퇴했으면 null. */
    private static String cardPublicId(Member author) {
        return author == null || author.isWithdrawn() ? null : author.getPublicId();
    }
}
