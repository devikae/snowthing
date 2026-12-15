package com.ikae.snowthing.domain.point.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 관리자 주간 포인트 랭킹 응답 (IKA-232).
 *
 * <p>내부 회원 번호(memberId)는 넣지 않는다. 관리자 회원 API가 모두 publicId로 회원을 가리키므로 같은 값을 준다. 내부 번호는 브라우저와 API 토큰
 * 사용자에게 보이지 않는 값으로 남겨 두고, 나중에 Powders 화면에 공개할 때 응답 모양을 바꾸지 않아도 되게 한다.
 *
 * @param available 포인트 서비스가 답했는지. false면 source와 entries는 비어 있다
 * @param source redis 또는 database. 포인트 서비스가 어느 쪽에서 답했는지다
 * @param weekStart 주 첫날(월요일, KST)
 * @param weekEnd 주 마지막 날(일요일, KST)
 * @param entries 위에서부터의 순위. 같은 점수면 먼저 그 점수에 닿은 회원이 위다
 * @param member publicId로 물은 회원의 순위. 묻지 않았으면 null
 */
public record AdminWeeklyRankingResponse(
        boolean available,
        String source,
        LocalDate weekStart,
        LocalDate weekEnd,
        List<Entry> entries,
        Entry member) {

    public static AdminWeeklyRankingResponse unavailable(LocalDate weekStart) {
        return new AdminWeeklyRankingResponse(
                false, null, weekStart, weekStart.plusDays(6), List.of(), null);
    }

    /**
     * @param rank 순위. 같은 점수와 같은 도달 시각이면 같은 순위다(1, 2, 2, 4). null이면 그 주 순위에 없다
     * @param publicId 회원 공개 ID. 탈퇴했거나 없는 회원이면 null
     * @param nickname 탈퇴했거나 없는 회원이면 "탈퇴한 회원"
     * @param points 그 주에 받은 포인트(양수 적립만)
     */
    public record Entry(Long rank, String publicId, String nickname, long points) {}
}
