package com.ikae.snowthing.domain.minigame;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.charactertest.service.CharacterNicknameFilter;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 1to50 기록. 기록은 하루(KST)만 보관한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class OneToFiftyService {

    static final int RANKING_SIZE = 30;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final OneToFiftyRecordRepository repository;

    @Transactional(readOnly = true)
    public OneToFiftyRecordResponse ranking() {
        return new OneToFiftyRecordResponse(null, todayRanking());
    }

    @Transactional
    public OneToFiftyRecordResponse save(OneToFiftyRecordRequest request) {
        if (CharacterNicknameFilter.isForbidden(request.name())) {
            throw new CustomException(ErrorCode.CHARACTER_NICKNAME_FORBIDDEN);
        }
        repository.save(
                new OneToFiftyRecord(request.name(), request.timeMs(), LocalDateTime.now(KST)));
        long rank = repository.countFaster(startOfToday(), request.timeMs()) + 1;
        return new OneToFiftyRecordResponse(rank, todayRanking());
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Seoul")
    public void deleteOld() {
        try {
            log.info("지난 1to50 기록 삭제 {}건", repository.deleteBefore(startOfToday()));
        } catch (RuntimeException e) {
            log.warn("지난 1to50 기록 삭제 실패: {}", e.getClass().getSimpleName(), e);
        }
    }

    private List<OneToFiftyRecordResponse.Entry> todayRanking() {
        return repository.findRanking(startOfToday(), PageRequest.of(0, RANKING_SIZE)).stream()
                .map(r -> new OneToFiftyRecordResponse.Entry(r.getName(), r.getTimeMs()))
                .toList();
    }

    private static LocalDateTime startOfToday() {
        return LocalDate.now(KST).atStartOfDay();
    }
}
