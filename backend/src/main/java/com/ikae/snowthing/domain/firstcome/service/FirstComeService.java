package com.ikae.snowthing.domain.firstcome.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ikae.snowthing.domain.firstcome.config.FirstComeProperties;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeEntryResponse;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeEventResponse;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeMyResultResponse;
import com.ikae.snowthing.domain.firstcome.repository.FirstComeWinnerRepository;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

/**
 * 선착순 신청 (IKA-231).
 *
 * <p>당첨은 레디스가 정한다({@link FirstComeRedisStore}). 신청 요청은 MySQL에 쓰지 않는다. 당첨 기록은 레디스 스트림을 거쳐 {@code
 * FirstComeWinRecorder}가 따로 적는다. 그래서 신청이 몰려도 DB 연결이 묶이지 않는다.
 *
 * <p>레디스가 실패하면 503이다. MySQL로 넘어가 따로 세면 정원을 넘을 수 있어서다. 내 결과와 남은 자리는 읽기라서 레디스가 안 되면 기록된 값으로 답한다.
 */
@Service
public class FirstComeService {

    private static final Logger log = LoggerFactory.getLogger(FirstComeService.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final FirstComeProperties properties;
    private final FirstComeEventLookup lookup;
    private final FirstComeRedisStore store;
    private final FirstComeWinnerRepository winnerRepository;
    private final MemberRepository memberRepository;
    private final Clock clock;

    public FirstComeService(
            FirstComeProperties properties,
            FirstComeEventLookup lookup,
            FirstComeRedisStore store,
            FirstComeWinnerRepository winnerRepository,
            MemberRepository memberRepository,
            Clock clock) {
        this.properties = properties;
        this.lookup = lookup;
        this.store = store;
        this.winnerRepository = winnerRepository;
        this.memberRepository = memberRepository;
        this.clock = clock;
    }

    public FirstComeEntryResponse enter(long eventId, long memberId) {
        if (!properties.enabled()) {
            throw new CustomException(ErrorCode.FIRST_COME_UNAVAILABLE);
        }
        FirstComeEventView event = lookup.get(eventId);
        LocalDateTime now = now();
        if (now.isBefore(event.opensAt())) {
            throw new CustomException(ErrorCode.FIRST_COME_NOT_OPEN);
        }
        if (!now.isBefore(event.closesAt())) {
            throw new CustomException(ErrorCode.FIRST_COME_CLOSED);
        }
        // 공지 뒤 새로 만든 계정은 받지 않는다(운영 정책 02). 회원 PK 한 번 읽기라 레디스 앞에 둬도 된다.
        boolean eligible =
                memberRepository
                        .findCreatedAtById(memberId)
                        .map(joinedAt -> joinedAt.isBefore(event.joinedBefore()))
                        .orElse(false);
        if (!eligible) {
            throw new CustomException(ErrorCode.FIRST_COME_NOT_ELIGIBLE);
        }
        FirstComeEntryOutcome outcome;
        try {
            outcome = store.enter(eventId, memberId, event.capacity(), expireAt(event));
        } catch (RuntimeException exception) {
            log.warn(
                    "first come redis failed event={} type={}",
                    eventId,
                    exception.getClass().getSimpleName());
            throw new CustomException(ErrorCode.FIRST_COME_UNAVAILABLE, exception);
        }
        Integer rank = outcome.rank() > 0 ? outcome.rank() : null;
        return new FirstComeEntryResponse(eventId, outcome.result().name(), rank);
    }

    public FirstComeEventResponse status(long eventId) {
        FirstComeEventView event = lookup.get(eventId);
        long taken = taken(eventId);
        long remaining = Math.max(0, event.capacity() - taken);
        LocalDateTime now = now();
        String status;
        if (now.isBefore(event.opensAt())) {
            status = "UPCOMING";
        } else if (!now.isBefore(event.closesAt())) {
            status = "CLOSED";
        } else if (remaining == 0) {
            status = "SOLD_OUT";
        } else {
            status = "OPEN";
        }
        return new FirstComeEventResponse(
                event.id(),
                event.title(),
                event.capacity(),
                taken,
                remaining,
                event.opensAt(),
                event.closesAt(),
                event.joinedBefore(),
                status);
    }

    public FirstComeMyResultResponse myResult(long eventId, long memberId) {
        lookup.get(eventId);
        Integer rank = null;
        if (properties.enabled()) {
            try {
                rank = store.rankOf(eventId, memberId);
            } catch (RuntimeException exception) {
                rank = recordedRank(eventId, memberId);
            }
        }
        if (rank == null) {
            // 레디스 해시가 만료됐거나(마감 하루 뒤) 기능이 꺼진 뒤에도 기록으로 답한다.
            rank = recordedRank(eventId, memberId);
        }
        return new FirstComeMyResultResponse(eventId, rank != null, rank);
    }

    private long taken(long eventId) {
        if (properties.enabled()) {
            try {
                long taken = store.taken(eventId);
                if (taken > 0) {
                    return taken;
                }
            } catch (RuntimeException exception) {
                // 기록된 수로 답한다. 스트림이 밀려 있으면 실제보다 적게 보일 수 있다.
            }
        }
        return winnerRepository.countByEventId(eventId);
    }

    private Integer recordedRank(long eventId, long memberId) {
        return winnerRepository
                .findByEventIdAndMemberId(eventId, memberId)
                .map(winner -> winner.getWinRank())
                .orElse(null);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), KST);
    }

    /** 당첨 해시는 마감 하루 뒤에 지운다. 그 뒤로는 MySQL 기록으로 답한다. */
    private static long expireAt(FirstComeEventView event) {
        return event.closesAt().plusDays(1).atZone(KST).toInstant().toEpochMilli();
    }
}
