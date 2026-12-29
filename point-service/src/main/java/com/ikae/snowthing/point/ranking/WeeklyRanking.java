package com.ikae.snowthing.point.ranking;

import java.util.List;

/**
 * 한 주의 랭킹 조회 결과.
 *
 * @param week 조회한 주
 * @param source 답한 곳. 레디스 정렬 집합이면 REDIS, point_history 집계면 DATABASE
 * @param entries 위에서부터의 순위
 * @param member 요청에 회원 번호가 있으면 그 회원의 순위. 이번 주 적립이 없으면 rank가 없고 points는 0이다
 */
public record WeeklyRanking(
        RankingWeek week, Source source, List<RankedMember> entries, RankedMember member) {

    public enum Source {
        REDIS,
        DATABASE
    }

    /** rank가 null이면 이번 주 순위에 없다. */
    public record RankedMember(Long rank, long memberId, long points) {}
}
