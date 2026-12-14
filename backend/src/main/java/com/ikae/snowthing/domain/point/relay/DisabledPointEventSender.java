package com.ikae.snowthing.domain.point.relay;

import java.util.List;
import java.util.Map;

/** 릴레이가 꺼져 있거나 큐 주소가 없을 때 쓴다. 워커가 이 값을 보고 DB를 건드리지 않는다. */
public class DisabledPointEventSender implements PointEventSender {

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public Map<Long, SendOutcome> send(List<PointEventMessage> messages) {
        throw new IllegalStateException("point relay is disabled");
    }
}
