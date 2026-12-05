package com.ikae.snowthing.point.consumer;

/**
 * 다시 받아도 처리할 수 없는 메시지. 소비자는 지우지 않고 남겨 DLQ로 보낸다.
 *
 * <p>메시지에 본문을 싣지 않는다. 로그에 남는 값은 짧은 이유 코드와 eventId(읽을 수 있었다면)뿐이다.
 */
public class UnprocessableMessageException extends RuntimeException {

    private final String reason;
    private final String eventId;

    public UnprocessableMessageException(String reason, String eventId) {
        super(reason, null, false, false);
        this.reason = reason;
        this.eventId = eventId;
    }

    public String reason() {
        return reason;
    }

    /** 본문에서 읽을 수 있었던 eventId. 없으면 null. */
    public String eventId() {
        return eventId;
    }
}
