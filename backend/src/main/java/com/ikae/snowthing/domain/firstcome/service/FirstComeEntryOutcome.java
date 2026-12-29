package com.ikae.snowthing.domain.firstcome.service;

/**
 * 레디스가 정한 신청 결과.
 *
 * @param rank WON, ALREADY_WON일 때 당첨 순번(1부터). SOLD_OUT이면 0
 */
public record FirstComeEntryOutcome(Result result, int rank) {

    public enum Result {
        /** 이번 신청으로 당첨됐다 */
        WON,
        /** 이미 당첨된 회원이 다시 신청했다. 순번은 처음 것 그대로다 */
        ALREADY_WON,
        /** 정원이 찼다 */
        SOLD_OUT
    }
}
