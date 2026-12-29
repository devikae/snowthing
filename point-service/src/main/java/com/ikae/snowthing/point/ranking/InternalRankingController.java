package com.ikae.snowthing.point.ranking;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.ikae.snowthing.point.ranking.WeeklyRanking.RankedMember;

/**
 * 백엔드 전용 주간 랭킹 조회 (IKA-232). 토큰 검사는 ServiceTokenInterceptor가 먼저 한다(scope rankings:read).
 *
 * <ul>
 *   <li>limit: 1~100. 범위를 벗어나면 가까운 끝값으로 맞춘다. 기본 20.
 *   <li>memberId: 있으면 그 회원의 순위와 점수를 member에 넣는다.
 *   <li>weekStart: 지난 주를 볼 때 그 주 월요일(yyyy-MM-dd). 없으면 이번 주. 월요일이 아니면 400.
 * </ul>
 *
 * <p>닉네임은 모른다. 백엔드가 회원 표에서 붙인다.
 */
@RestController
public class InternalRankingController {

    private final WeeklyRankingService ranking;

    public InternalRankingController(WeeklyRankingService ranking) {
        this.ranking = ranking;
    }

    @GetMapping("/internal/rankings/weekly")
    public WeeklyRankingBody weekly(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) String weekStart) {
        RankingWeek week = weekStart == null ? ranking.currentWeek() : parseWeek(weekStart);
        WeeklyRanking result = ranking.read(week, limit, memberId);
        return new WeeklyRankingBody(
                result.week().start(),
                result.week().lastDay(),
                result.source().name().toLowerCase(),
                result.entries(),
                result.member());
    }

    private static RankingWeek parseWeek(String text) {
        try {
            return new RankingWeek(LocalDate.parse(text));
        } catch (DateTimeException | IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    /**
     * @param weekStart 주 첫날(월요일)
     * @param weekEnd 주 마지막 날(일요일)
     * @param source redis 또는 database
     */
    public record WeeklyRankingBody(
            LocalDate weekStart,
            LocalDate weekEnd,
            String source,
            List<RankedMember> entries,
            RankedMember member) {}
}
