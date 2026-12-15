package com.ikae.snowthing.point.ranking;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 이번 주 랭킹을 기동 때와 10분마다 DB에서 다시 만든다 (IKA-232). 월요일 0시부터 한 시간 동안은 지난 주도 함께 다시 만든다. 플래그가 꺼져 있으면 아무것도
 * 하지 않는다.
 *
 * <p>커밋 뒤 반영을 놓친 적립(반영 전 종료, 레디스 순간 장애, 문이 닫혀 건너뜀)은 여기서 고쳐진다. 고쳐지기까지 최대 한 간격이 걸린다.
 *
 * <p>월요일 0시가 지난 첫 재구성 전까지는 새 주의 표시(built)가 없어 조회가 DB로 간다. 그래서 새 주를 따로 미리 만들지 않는다.
 */
@Component
public class RankingRebuildScheduler {

    private final WeeklyRankingService ranking;

    public RankingRebuildScheduler(WeeklyRankingService ranking) {
        this.ranking = ranking;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        ranking.rebuildRecentWeeks();
    }

    @Scheduled(
            initialDelayString = "${snowthing.point.ranking.rebuild-interval:10m}",
            fixedDelayString = "${snowthing.point.ranking.rebuild-interval:10m}")
    public void rebuildCurrentWeek() {
        ranking.rebuildRecentWeeks();
    }
}
