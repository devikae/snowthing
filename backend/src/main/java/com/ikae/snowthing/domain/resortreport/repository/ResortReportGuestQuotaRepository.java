package com.ikae.snowthing.domain.resortreport.repository;

import java.time.LocalDate;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ikae.snowthing.domain.resortreport.entity.ResortReportSource;

import lombok.RequiredArgsConstructor;

/** 파트너 미연결 사용자의 하루 제보 수 (086). 제보 저장과 같은 트랜잭션에서 부른다. */
@Repository
@RequiredArgsConstructor
public class ResortReportGuestQuotaRepository {

    private final JdbcTemplate jdbc;

    /**
     * 오늘 한 건을 잡는다. 한도 안이면 true.
     *
     * <p>INSERT ... ON DUPLICATE KEY UPDATE 한 문장이 처음부터 배타 잠금을 잡아 같은 키의 동시 요청을 커밋까지 줄 세운다. INSERT
     * IGNORE 뒤 UPDATE로 나누면 두 요청이 공유 잠금을 함께 잡은 채 서로 배타 잠금을 기다려 교착이 난다. 한도를 넘었으면 호출자가 예외를 던져 트랜잭션을
     * 롤백하므로 올린 수도 돌아간다.
     */
    public boolean reserve(ResortReportSource source, String key, LocalDate date, int limit) {
        jdbc.update(
                "INSERT INTO resort_report_guest_quota (source, partner_user_key, quota_date,"
                        + " report_count) VALUES (?, ?, ?, 1)"
                        + " ON DUPLICATE KEY UPDATE report_count = report_count + 1",
                source.name(),
                key,
                date);
        Integer count =
                jdbc.queryForObject(
                        "SELECT report_count FROM resort_report_guest_quota"
                                + " WHERE source = ? AND partner_user_key = ? AND quota_date = ?",
                        Integer.class,
                        source.name(),
                        key,
                        date);
        return count != null && count <= limit;
    }

    /** 지난 날짜 행을 지운다. 매달 제보 정리와 함께 돈다. */
    public int deleteBefore(LocalDate date) {
        return jdbc.update("DELETE FROM resort_report_guest_quota WHERE quota_date < ?", date);
    }
}
