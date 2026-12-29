package com.ikae.snowthing.domain.firstcome.stream;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.domain.firstcome.entity.FirstComeWinner;
import com.ikae.snowthing.domain.firstcome.repository.FirstComeWinnerRepository;

/**
 * 당첨을 first_come_winner에 적는다 (IKA-231).
 *
 * <p>같은 항목이 두 번 오는 경우(ACK 전에 서버가 죽어 다른 서버가 가져감)는 UNIQUE(이벤트, 회원)이 막는다. 먼저 있는지 보고, 동시에 들어와 저장이 깨지면
 * 다시 본다. 같은 회원이 이미 있으면 재전달, 없으면 순번이 겹친 것이라 격리 대상이다.
 *
 * <p>항목 하나가 insert 한 번이라 따로 트랜잭션을 열지 않는다(저장소 기본 트랜잭션).
 */
@Component
public class FirstComeWinRecorder implements FirstComeWinWriter {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final FirstComeWinnerRepository repository;
    private final Clock clock;

    public FirstComeWinRecorder(FirstComeWinnerRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    public Result write(FirstComeWin win) {
        if (recorded(win)) {
            return Result.ALREADY_RECORDED;
        }
        try {
            repository.saveAndFlush(
                    new FirstComeWinner(
                            win.eventId(),
                            win.memberId(),
                            win.rank(),
                            win.wonAt(),
                            win.entryId(),
                            LocalDateTime.ofInstant(clock.instant(), KST)));
            return Result.RECORDED;
        } catch (DataIntegrityViolationException exception) {
            return recorded(win) ? Result.ALREADY_RECORDED : Result.CONFLICT;
        }
    }

    private boolean recorded(FirstComeWin win) {
        return repository.findByEventIdAndMemberId(win.eventId(), win.memberId()).isPresent();
    }
}
