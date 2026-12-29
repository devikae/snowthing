package com.ikae.snowthing.point.ranking;

/**
 * 정렬 집합 점수 하나에 "이번 주 포인트"와 "그 점수에 먼저 닿은 순서"를 함께 담는다.
 *
 * <pre>
 * score = points × 1,000,000 + (999,999 − reachedSeconds)
 * </pre>
 *
 * <ul>
 *   <li>reachedSeconds는 그 회원의 이번 주 합계가 지금 값이 된 시각(마지막 양수 적립의 사건 시각)을 주 시작부터 센 초다. 0부터 604,799까지라
 *       1,000,000보다 작다. 그래서 아래 자리는 위 자리(포인트)를 넘보지 않는다.
 *   <li>포인트가 크면 점수가 크다. 포인트가 같으면 먼저 닿은 쪽(reachedSeconds가 작은 쪽)의 점수가 크다. 정렬 집합을 큰 점수부터 읽으면 그대로 순위다.
 *   <li>double은 2^53(약 9.0×10^15)까지 정수를 정확히 담는다. 포인트가 9×10^9 미만이면 어긋나지 않는다. 한 주 최대치는 댓글 하루 100점과 출석
 *       10점을 7일 모아 770점이다.
 *   <li>포인트와 초가 모두 같으면 점수가 같다. 그때 순위는 같은 등수(1, 2, 2, 4)로 주고, 화면 순서는 회원 번호 오름차순이다.
 * </ul>
 */
public final class RankingScore {

    static final long SCALE = 1_000_000L;
    static final long MAX_POINTS = 9_000_000_000L;

    private RankingScore() {}

    public static double encode(long points, long reachedSeconds) {
        if (points < 0 || points >= MAX_POINTS) {
            throw new IllegalArgumentException("points out of range: " + points);
        }
        if (reachedSeconds < 0 || reachedSeconds >= RankingWeek.SECONDS_PER_WEEK) {
            throw new IllegalArgumentException("reachedSeconds out of range: " + reachedSeconds);
        }
        return (double) (points * SCALE + (SCALE - 1 - reachedSeconds));
    }

    public static long points(double score) {
        return ((long) score) / SCALE;
    }

    public static long reachedSeconds(double score) {
        return SCALE - 1 - ((long) score) % SCALE;
    }
}
