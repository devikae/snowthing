package com.ikae.snowthing.domain.resortreport.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.resortreport.entity.ResortReport;

/**
 * 리조트 하나의 오늘(KST) 설질 제보 공개 조회(IKA-234). 파우더스 스키장 화면이 부른다.
 *
 * @param todayCount 오늘 보이는 제보 수(숨김, 삭제 제외)
 * @param latestReportedAt 가장 최근 제보 시각. 오늘 제보가 없으면 null
 * @param reports 최근 제보. 최신순, 같은 시각이면 ID 큰 순
 */
public record PublicSnowReportResponse(
        String resortCode,
        String resortName,
        LocalDate date,
        long todayCount,
        OffsetDateTime latestReportedAt,
        List<Item> reports) {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public static PublicSnowReportResponse of(
            Resort resort, LocalDate date, long todayCount, List<ResortReport> reports) {
        List<Item> items = reports.stream().map(Item::from).toList();
        return new PublicSnowReportResponse(
                resort.getCode(),
                resort.getName(),
                date,
                todayCount,
                items.isEmpty() ? null : items.get(0).createdAt(),
                items);
    }

    /**
     * 제보 하나. 사진은 눈팅 설질 제보에 없어 내려 주지 않는다.
     *
     * @param authorNickname 회원 닉네임. 파우더스 미연결 사용자는 "파우더스 사용자"
     * @param source SNOWTHING(눈팅 회원) 또는 POWDERS(파우더스 미연결 사용자)
     */
    public record Item(
            Long reportId,
            String content,
            String authorNickname,
            String source,
            OffsetDateTime createdAt) {
        static Item from(ResortReport report) {
            return new Item(
                    report.getId(),
                    report.getContent(),
                    report.authorDisplayName(),
                    report.getSource().name(),
                    report.getCreatedAt().atZone(KST).toOffsetDateTime());
        }
    }
}
