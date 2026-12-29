package com.ikae.snowthing.point.account;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 적립 요청 한 건. 큐 메시지의 type마다 하나씩 있다(설계 01_point_sqs.md 8장, IKA-232에서 출석을 더했다).
 *
 * <p>소비자는 종류에 따라 {@link PointLedger}의 다른 메서드를 부른다. 세 값은 모든 종류에 공통이다.
 */
public sealed interface AccrualRequest permits CommentAccrual, LoginAccrual {

    UUID eventId();

    long memberId();

    OffsetDateTime occurredAt();
}
