package com.ikae.snowthing.point.account;

/** 적립 요청 한 건의 처리 결과. 세 경우 모두 정상 처리라 소비자(P7)는 메시지를 지운다. */
public enum AccrualOutcome {
    /** 내역을 남기고 잔액을 올렸다. */
    ACCRUED,
    /** 이미 처리한 eventId다. 아무것도 바꾸지 않았다. */
    DUPLICATE,
    /** 하루 상한에 걸렸다. 내역만 0점으로 남기고 잔액은 그대로다. */
    CAPPED
}
