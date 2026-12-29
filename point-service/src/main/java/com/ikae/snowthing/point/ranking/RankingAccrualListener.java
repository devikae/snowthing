package com.ikae.snowthing.point.ranking;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.ikae.snowthing.point.account.PointAccruedEvent;

/**
 * 적립 트랜잭션이 커밋된 뒤에만 랭킹에 더한다 (IKA-232). 롤백된 적립은 이 메서드에 오지 않는다.
 *
 * <p>커밋 뒤에 돌므로 여기서 무엇이 실패해도 적립은 되돌아가지 않는다. 그래도 예외를 소비자까지 올리지 않는다. 올라가면 소비자가 메시지를 지우지 않아 같은 메시지를 다시
 * 받는다(그때는 DUPLICATE로 끝나 해는 없지만 쓸데없는 재처리다).
 *
 * <p>커밋과 이 반영 사이에 서버가 죽으면 그 적립은 랭킹에 빠진다. 다음 재구성(10분마다, 기동 때)이 DB에서 다시 세어 고친다.
 */
@Component
public class RankingAccrualListener {

    private final WeeklyRankingService ranking;

    public RankingAccrualListener(WeeklyRankingService ranking) {
        this.ranking = ranking;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAccrued(PointAccruedEvent event) {
        try {
            ranking.recordAccrual(event);
        } catch (RuntimeException ignored) {
            // recordAccrual은 레디스 오류를 스스로 삼킨다. 여기까지 온 예외(잘못된 시각 등)도 적립 흐름에 올리지 않는다.
        }
    }
}
