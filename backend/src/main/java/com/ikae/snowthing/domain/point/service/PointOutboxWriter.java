package com.ikae.snowthing.domain.point.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.comment.entity.Comment;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.point.repository.PointOutboxRepository;

/**
 * 댓글이 공개되는 트랜잭션에서 포인트 적립 요청을 point_outbox에 쓴다 (IKA-130).
 *
 * <p>MANDATORY라서 트랜잭션 밖에서 부르면 바로 실패한다. 댓글이 롤백되면 적립 요청도 함께 사라지고, 커밋되면 반드시 남는다. INSERT가 실패하면 댓글도
 * 롤백된다.
 *
 * <p>부르는 곳은 댓글이 다른 사람에게 보이게 되는 세 경로다. 새 댓글(보류 아님), 관리자 보류 공개, 작성자가 고쳐서 보류 해제. eventId가 댓글에서 정해지므로
 * 같은 댓글이 몇 번 공개되어도 행은 하나다. 비회원 댓글은 받을 계정이 없어 쓰지 않는다. 회원의 익명 댓글과 AI 회원 댓글은 사람 회원과 똑같이 쓴다. 판단은 플래그와
 * 댓글 객체만 보고 DB를 더 조회하지 않는다.
 */
@Component
public class PointOutboxWriter {

    public static final String COMMENT_CREATED = "COMMENT_CREATED";
    public static final int PAYLOAD_VERSION = 1;

    /**
     * occurredAt은 소비자가 KST 날짜로 하루 상한을 셀 때 쓰므로 JVM 기본 시간대에 기대지 않는다. 운영 컨테이너는 TZ=Asia/Seoul이지만 CI 같은
     * UTC JVM에서는 9시간 어긋난 값이 들어간다.
     */
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PointOutboxRepository outbox;
    private final Clock clock;
    private final boolean enqueueEnabled;

    public PointOutboxWriter(
            PointOutboxRepository outbox,
            Clock clock,
            @Value("${snowthing.point.enqueue-enabled:false}") boolean enqueueEnabled) {
        this.outbox = outbox;
        this.clock = clock;
        this.enqueueEnabled = enqueueEnabled;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void commentCreated(Comment comment) {
        if (!enqueueEnabled) {
            return;
        }
        Member member = comment.getMember();
        if (member == null) {
            return;
        }
        outbox.insertIfAbsent(
                commentCreatedEventId(comment.getId()),
                COMMENT_CREATED,
                member.getId(),
                comment.getId(),
                PAYLOAD_VERSION,
                LocalDateTime.now(clock.withZone(KST)).truncatedTo(ChronoUnit.MICROS));
    }

    /** 같은 댓글의 적립 사건은 항상 같은 ID가 된다. 무작위 UUID면 다시 공개될 때마다 새 사건이 되어 두 번 적립된다. */
    public static String commentCreatedEventId(long commentId) {
        return UUID.nameUUIDFromBytes(
                        (COMMENT_CREATED + ":" + commentId).getBytes(StandardCharsets.UTF_8))
                .toString();
    }
}
