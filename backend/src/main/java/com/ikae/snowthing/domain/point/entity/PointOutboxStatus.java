package com.ikae.snowthing.domain.point.entity;

/**
 * 포인트 이벤트 전송 상태 (071).
 *
 * <ul>
 *   <li>PENDING: 대기. due_at 이후 릴레이의 선점 대상
 *   <li>PROCESSING: 릴레이가 선점함. claim_token과 lease_until이 소유권이다
 *   <li>SENT: SQS가 받음. 적립 완료를 뜻하지 않는다
 *   <li>FAILED: 발신자 잘못으로 거절됨. 운영자가 확인한다
 * </ul>
 */
public enum PointOutboxStatus {
    PENDING,
    PROCESSING,
    SENT,
    FAILED
}
