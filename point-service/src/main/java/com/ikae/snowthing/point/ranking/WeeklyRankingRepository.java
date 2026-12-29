package com.ikae.snowthing.point.ranking;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * point_history에서 한 주의 합계를 바로 집계한다 (IKA-232). 두 곳에서 쓴다.
 *
 * <ul>
 *   <li>레디스 재구성: 이번 주 전체를 읽어 정렬 집합을 다시 만든다(10분마다, 기동 때).
 *   <li>DB 대체 조회: 랭킹 플래그가 꺼져 있거나 레디스가 실패하면 조회마다 집계한다.
 * </ul>
 *
 * <p>규칙은 레디스와 같다. 양수 적립만 더하고(amount = 0인 상한 내역은 빠진다), 닿은 시각은 마지막 양수 적립의 occurred_at을 주 시작부터 초로 센
 * 값이다. 주 범위는 occurred_at(KST)로 정한다.
 *
 * <p>point_history에는 occurred_at만으로 찾는 인덱스가 없어 주 범위 조건은 표 전체를 읽는다. 스키마를 바꾸지 않으려고 그대로 둔다. 행 수에 따른
 * 비용은 ADR-4701의 측정과 재검토 조건에 있다.
 */
@Repository
public class WeeklyRankingRepository {

    private static final String WEEK_TOTALS =
            """
            SELECT member_id, SUM(amount) AS points,
                   TIMESTAMPDIFF(SECOND, :start, MAX(occurred_at)) AS reached
              FROM point_history
             WHERE occurred_at >= :start AND occurred_at < :end AND amount > 0
             GROUP BY member_id
            """;

    private final JdbcClient jdbc;

    public WeeklyRankingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 이번 주에 적립이 있는 모든 회원의 합계. 순서는 정하지 않는다. */
    public List<MemberTotal> totals(RankingWeek week) {
        return jdbc.sql(WEEK_TOTALS)
                .param("start", week.startAt())
                .param("end", week.endExclusive())
                .query(
                        (rs, rowNum) ->
                                new MemberTotal(
                                        rs.getLong("member_id"),
                                        rs.getLong("points"),
                                        rs.getLong("reached")))
                .list();
    }

    /** 순위 순서대로 위에서 limit명. */
    public List<MemberTotal> top(RankingWeek week, int limit) {
        return jdbc.sql(
                        WEEK_TOTALS
                                + " ORDER BY points DESC, reached ASC, member_id ASC LIMIT :limit")
                .param("start", week.startAt())
                .param("end", week.endExclusive())
                .param("limit", limit)
                .query(
                        (rs, rowNum) ->
                                new MemberTotal(
                                        rs.getLong("member_id"),
                                        rs.getLong("points"),
                                        rs.getLong("reached")))
                .list();
    }

    /** 한 회원의 이번 주 합계. 적립이 없으면 빈 값이다. 회원 인덱스(idx_point_history_member)로 그 회원 행만 읽는다. */
    public Optional<MemberTotal> total(RankingWeek week, long memberId) {
        return jdbc.sql(
                        """
                        SELECT SUM(amount) AS points,
                               TIMESTAMPDIFF(SECOND, :start, MAX(occurred_at)) AS reached
                          FROM point_history
                         WHERE member_id = :memberId
                           AND occurred_at >= :start AND occurred_at < :end AND amount > 0
                        """)
                .param("start", week.startAt())
                .param("end", week.endExclusive())
                .param("memberId", memberId)
                .query(
                        (rs, rowNum) -> {
                            long points = rs.getLong("points");
                            return rs.wasNull()
                                    ? null
                                    : new MemberTotal(memberId, points, rs.getLong("reached"));
                        })
                .optional();
    }

    /** 이 합계보다 앞선 회원 수 + 1. 포인트와 닿은 시각이 모두 같은 회원은 앞서지 않는다(같은 등수). */
    public long rankOf(RankingWeek week, MemberTotal total) {
        Long ahead =
                jdbc.sql(
                                "SELECT COUNT(*) FROM ("
                                        + WEEK_TOTALS
                                        + " HAVING points > :points OR (points = :points AND reached < :reached)"
                                        + ") ahead")
                        .param("start", week.startAt())
                        .param("end", week.endExclusive())
                        .param("points", total.points())
                        .param("reached", total.reachedSeconds())
                        .query(Long.class)
                        .single();
        return ahead + 1;
    }
}
