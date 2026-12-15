package com.ikae.snowthing.domain.firstcome.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.admin.log.AdminActionLogger;
import com.ikae.snowthing.domain.admin.log.AdminActionType;
import com.ikae.snowthing.domain.admin.log.AdminTargetType;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeEventCreateRequest;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeEventResponse;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeWinnerResponse;
import com.ikae.snowthing.domain.firstcome.entity.FirstComeEvent;
import com.ikae.snowthing.domain.firstcome.repository.FirstComeEventRepository;
import com.ikae.snowthing.domain.firstcome.repository.FirstComeWinnerRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

/** 관리자가 선착순 이벤트를 만들고 당첨 기록을 본다 (IKA-231). 이벤트는 만든 뒤 바꾸지 않는다. */
@Service
public class FirstComeAdminService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final FirstComeEventRepository eventRepository;
    private final FirstComeWinnerRepository winnerRepository;
    private final AdminActionLogger actionLogger;
    private final FirstComeService firstComeService;
    private final Clock clock;

    public FirstComeAdminService(
            FirstComeEventRepository eventRepository,
            FirstComeWinnerRepository winnerRepository,
            AdminActionLogger actionLogger,
            FirstComeService firstComeService,
            Clock clock) {
        this.eventRepository = eventRepository;
        this.winnerRepository = winnerRepository;
        this.actionLogger = actionLogger;
        this.firstComeService = firstComeService;
        this.clock = clock;
    }

    @Transactional
    public Long create(FirstComeEventCreateRequest request, Long adminMemberId) {
        if (request.capacity() < 1
                || request.capacity() > 10_000
                || !request.opensAt().isBefore(request.closesAt())) {
            throw new CustomException(ErrorCode.FIRST_COME_INVALID);
        }
        FirstComeEvent event =
                eventRepository.save(
                        new FirstComeEvent(
                                request.title().strip(),
                                request.capacity(),
                                request.opensAt(),
                                request.closesAt(),
                                adminMemberId,
                                LocalDateTime.ofInstant(clock.instant(), KST)));
        actionLogger.record(
                AdminActionType.FIRST_COME_EVENT_CREATE,
                AdminTargetType.FIRST_COME_EVENT,
                event.getId(),
                event.getTitle());
        return event.getId();
    }

    public FirstComeEventResponse get(long eventId) {
        return firstComeService.status(eventId);
    }

    @Transactional(readOnly = true)
    public List<FirstComeWinnerResponse> winners(long eventId) {
        if (!eventRepository.existsById(eventId)) {
            throw new CustomException(ErrorCode.FIRST_COME_EVENT_NOT_FOUND);
        }
        return winnerRepository.findAllByEventIdOrderByWinRankAscIdAsc(eventId).stream()
                .map(
                        w ->
                                new FirstComeWinnerResponse(
                                        w.getWinRank(), w.getMemberId(), w.getWonAt()))
                .toList();
    }
}
