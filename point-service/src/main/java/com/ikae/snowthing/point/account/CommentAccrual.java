package com.ikae.snowthing.point.account;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * 댓글 작성 적립 요청. 큐 메시지(설계 8장)에서 적립에 필요한 값만 옮긴다.
 *
 * @param eventId 사건 ID. 같은 값이 다시 오면 적립하지 않는다
 * @param memberId 메인 DB member_id
 * @param commentId 메인 DB comment_id
 * @param occurredAt 사건 시각. 하루 상한의 날짜는 이 시각의 KST 날짜로 정한다
 */
public record CommentAccrual(UUID eventId, long memberId, long commentId, OffsetDateTime occurredAt)
        implements AccrualRequest {

    public CommentAccrual {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (memberId <= 0) {
            throw new IllegalArgumentException("memberId must be positive");
        }
        if (commentId <= 0) {
            throw new IllegalArgumentException("commentId must be positive");
        }
    }
}
