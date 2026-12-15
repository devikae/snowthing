package com.ikae.snowthing.domain.point.service;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.point.dto.AdminWeeklyRankingResponse;
import com.ikae.snowthing.domain.point.dto.AdminWeeklyRankingResponse.Entry;
import com.ikae.snowthing.domain.point.lookup.PointRankingClient;
import com.ikae.snowthing.domain.point.lookup.PointRankingClient.RankingBody;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;

/**
 * 관리자 주간 포인트 랭킹 (IKA-232). 순위와 점수는 포인트 서비스가 주고, 닉네임과 publicId는 여기서 회원 표 한 번 조회로 붙인다.
 *
 * <p>AI 회원도 그대로 포함한다. 탈퇴했거나 회원 표에 없는 번호는 순위는 그대로 두고 이름만 "탈퇴한 회원"으로 가린다. 순위를 빼면 다른 회원의 순위가 포인트 서비스
 * 응답과 어긋난다.
 */
@Service
@RequiredArgsConstructor
public class AdminPointRankingService {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PointRankingClient client;
    private final MemberRepository members;
    private final Clock clock;

    @Transactional(readOnly = true)
    public AdminWeeklyRankingResponse weekly(int limit, String publicId, LocalDate weekStart) {
        if (weekStart != null && weekStart.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new CustomException(ErrorCode.INVALID_INPUT, "weekStart는 월요일이어야 합니다.");
        }
        LocalDate week = weekStart != null ? weekStart : currentWeek();
        Long memberId = null;
        if (publicId != null) {
            Optional<Member> member = members.findByPublicId(publicId);
            if (member.isEmpty()) {
                throw new CustomException(ErrorCode.MEMBER_NOT_FOUND);
            }
            memberId = member.get().getId();
        }
        int clamped = Math.clamp(limit, 1, MAX_LIMIT);
        Optional<RankingBody> body = client.fetch(clamped, memberId, weekStart);
        if (body.isEmpty()) {
            return AdminWeeklyRankingResponse.unavailable(week);
        }
        RankingBody ranking = body.get();
        Map<Long, Member> byId = loadMembers(ranking);
        List<Entry> entries = new ArrayList<>(ranking.entries().size());
        for (PointRankingClient.Entry entry : ranking.entries()) {
            entries.add(toEntry(entry, byId));
        }
        return new AdminWeeklyRankingResponse(
                true,
                ranking.source(),
                ranking.weekStart(),
                ranking.weekEnd(),
                entries,
                ranking.member() != null ? toEntry(ranking.member(), byId) : null);
    }

    LocalDate currentWeek() {
        return LocalDate.now(clock.withZone(KST))
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private Map<Long, Member> loadMembers(RankingBody ranking) {
        Set<Long> ids = new HashSet<>();
        ranking.entries().forEach(entry -> ids.add(entry.memberId()));
        if (ranking.member() != null) {
            ids.add(ranking.member().memberId());
        }
        Map<Long, Member> byId = new HashMap<>();
        if (!ids.isEmpty()) {
            members.findAllById(ids).forEach(member -> byId.put(member.getId(), member));
        }
        return byId;
    }

    private static Entry toEntry(PointRankingClient.Entry entry, Map<Long, Member> byId) {
        Member member = byId.get(entry.memberId());
        if (member == null || member.getStatus() == MemberStatus.WITHDRAWN) {
            return new Entry(entry.rank(), null, Member.WITHDRAWN_NICKNAME, entry.points());
        }
        return new Entry(entry.rank(), member.getPublicId(), member.getNickname(), entry.points());
    }
}
