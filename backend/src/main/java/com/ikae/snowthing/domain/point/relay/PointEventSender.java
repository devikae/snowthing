package com.ikae.snowthing.domain.point.relay;

import java.util.List;
import java.util.Map;

/** 포인트 이벤트를 큐로 보낸다. 운영은 SQS, 릴레이가 꺼져 있거나 큐 주소가 없으면 아무것도 하지 않는 구현이다. */
public interface PointEventSender {

    /** false면 워커가 선점도 하지 않는다. */
    boolean enabled();

    /**
     * 메시지를 한 번에 보낸다. 받은 메시지마다 결과를 하나씩 돌려준다(키는 outboxId). 호출 자체가 실패해도 예외를 던지지 않고 모든 메시지를 재시도로 돌려준다.
     */
    Map<Long, SendOutcome> send(List<PointEventMessage> messages);
}
