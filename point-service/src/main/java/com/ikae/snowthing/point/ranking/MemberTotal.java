package com.ikae.snowthing.point.ranking;

/**
 * 한 회원의 이번 주 합계.
 *
 * @param memberId 메인 DB member_id
 * @param points 이번 주에 실제로 오른 점수의 합(양수 적립만)
 * @param reachedSeconds 합계가 지금 값이 된 시각. 주 시작부터 센 초
 */
public record MemberTotal(long memberId, long points, long reachedSeconds) {

    /** 정렬 순서: 포인트 내림차순, 먼저 닿은 순, 회원 번호 오름차순. */
    public boolean ranksBefore(MemberTotal other) {
        if (points != other.points) {
            return points > other.points;
        }
        if (reachedSeconds != other.reachedSeconds) {
            return reachedSeconds < other.reachedSeconds;
        }
        return memberId < other.memberId;
    }

    /** 포인트와 닿은 시각이 모두 같으면 같은 등수다. */
    public boolean tiesWith(MemberTotal other) {
        return points == other.points && reachedSeconds == other.reachedSeconds;
    }
}
