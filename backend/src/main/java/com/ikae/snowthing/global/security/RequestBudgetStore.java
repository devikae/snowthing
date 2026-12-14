package com.ikae.snowthing.global.security;

import java.util.List;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Decision;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;

/**
 * 속도 제한 창을 두는 곳. MySQL과 Redis 구현이 같은 뜻으로 동작해야 한다(IKA-133).
 *
 * <ul>
 *   <li>acquire: 키 순서로 정렬된 상한을 받는다. 하나라도 차 있으면 아무 창도 쓰지 않고 거절한다. 모두 비어 있으면 모두 하나씩 쓴다. 만료된 창은 1부터 다시
 *       센다. sliding 상한은 허용될 때마다 만료를 지금 + duration으로 미룬다.
 *   <li>reset: 창을 지운다.
 *   <li>refund: 쓴 횟수 하나를 돌려준다. 0 아래로 내려가지 않고 만료는 그대로 둔다.
 * </ul>
 *
 * <p>Redis 구현은 연결이나 명령 실패를 예외로 던진다. 어느 저장소로 보낼지와 실패 시 전환은 {@link SharedRequestLimiter}가 정한다.
 */
public interface RequestBudgetStore {
    Decision acquire(List<Limit> sortedLimits);

    void reset(String key);

    void refund(String key);
}
