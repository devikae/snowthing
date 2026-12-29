package com.ikae.snowthing.point.account;

import java.time.OffsetDateTime;

/**
 * 잔액이 실제로 오른 적립(ACCRUED) 한 건 (IKA-232). 적립 트랜잭션 안에서 발행하고, 주간 랭킹은 커밋 뒤에만 받는다
 * (RankingAccrualListener). 중복(DUPLICATE)과 상한(CAPPED)은 발행하지 않는다.
 *
 * @param memberId 적립받은 회원
 * @param amount 오른 점수. 언제나 양수다
 * @param occurredAt 사건 시각. 랭킹의 주와 동점 순서는 처리 시각이 아니라 이 값으로 정한다
 */
public record PointAccruedEvent(long memberId, int amount, OffsetDateTime occurredAt) {}
