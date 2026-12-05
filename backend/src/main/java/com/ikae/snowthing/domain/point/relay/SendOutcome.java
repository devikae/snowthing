package com.ikae.snowthing.domain.point.relay;

/**
 * 메시지 한 건의 전송 결과.
 *
 * <p>쪽지 메일과 달리 "결과 모름"을 따로 두지 않는다. 응답을 잃었을 때도 재시도로 본다. SQS가 받았는데 응답만 잃었다면 같은 메시지가 큐에 두 번 들어가지만, 같은
 * eventId라 소비자가 한 번만 적립한다(설계 6장, 9장).
 */
public sealed interface SendOutcome {

    /** 큐가 받았다. */
    record Sent(String messageId) implements SendOutcome {}

    /** 보내지 못했거나 받았는지 모른다. 백오프 뒤 다시 보낸다. */
    record Retry(String code) implements SendOutcome {}

    /** 큐가 발신자 잘못으로 거절했다(SenderFault). 다시 보내도 같은 결과라 FAILED로 남긴다. */
    record Rejected(String code) implements SendOutcome {}
}
