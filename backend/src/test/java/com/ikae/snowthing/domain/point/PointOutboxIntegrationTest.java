package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.comment.repository.CommentRepository;
import com.ikae.snowthing.domain.contentfilter.service.FilterHoldAdminService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 포인트 적립 요청 outbox 통합 테스트 (IKA-130, 적재 플래그 켜짐). 실제 MySQL에서 댓글 서비스와 보류 검토 서비스를 거친다.
 *
 * <p>적립 시점은 설계(01_point_sqs.md 결정 P-7)대로 "다른 사람에게 보이게 되는 순간"이다. 새 댓글은 저장 때, 보류 댓글은 관리자 공개나 작성자 수정으로
 * 풀릴 때 한 번 쓴다. occurredAt은 공개 시각(KST)이고 상태는 PENDING으로 시작한다.
 */
class PointOutboxIntegrationTest extends PointOutboxTestSupport {

    @Autowired private TransactionTemplate transactions;
    @Autowired private CommentRepository commentRepository;
    @Autowired private FilterHoldAdminService filterHolds;

    private Member writerMember;
    private Member admin;
    private String postPublicId;

    @BeforeEach
    void setUp() {
        writerMember = member("pw");
        admin = member("pa", Role.ROLE_ADMIN);
        postPublicId = post(writerMember);
        addBannedWord();
    }

    @Nested
    @DisplayName("경로별 페이로드")
    class Payload {

        @Test
        @DisplayName("새 댓글: 저장 시각을 occurredAt으로 한 PENDING 한 행이고 eventId는 댓글에서 정해진다")
        void createPath() {
            LocalDateTime before = nowKst().truncatedTo(ChronoUnit.MICROS);
            long commentId = comment(postPublicId, writerMember, "오늘 설질 좋네요");
            LocalDateTime after = nowKst();

            List<OutboxRow> rows = rows(commentId);
            assertThat(rows).hasSize(1);
            assertPayload(rows.get(0), commentId, writerMember.getId(), before, after);
        }

        @Test
        @DisplayName("회원의 익명 댓글: 화면에는 익명이어도 memberId는 실제 작성 회원이다")
        void anonymousCreatePath() {
            LocalDateTime before = nowKst().truncatedTo(ChronoUnit.MICROS);
            long commentId = comment(postPublicId, writerMember, null, "익명으로 남겨요", true);
            LocalDateTime after = nowKst();

            List<OutboxRow> rows = rows(commentId);
            assertThat(rows).hasSize(1);
            assertPayload(rows.get(0), commentId, writerMember.getId(), before, after);
        }

        @Test
        @DisplayName("관리자 보류 공개: occurredAt은 작성 시각이 아니라 공개 시각이다")
        void adminReleasePath() {
            Member other = member("po");
            long commentId = comment(postPublicId, other, "이건 " + banned + " 입니다");
            assertThat(rows(commentId)).isEmpty();

            LocalDateTime before = nowKst().truncatedTo(ChronoUnit.MICROS);
            filterHolds.release(holdId(commentId));
            LocalDateTime after = nowKst();

            List<OutboxRow> rows = rows(commentId);
            assertThat(rows).hasSize(1);
            // before는 댓글 저장이 끝난 뒤 잡았으므로 occurredAt이 그 뒤라는 것은 저장 시각이 아니라 공개 시각이라는 뜻이다.
            assertPayload(rows.get(0), commentId, other.getId(), before, after);
        }

        @Test
        @DisplayName("작성자 수정으로 보류 해제: occurredAt은 고친 시각이다. 익명 댓글도 실제 회원이 받는다")
        void editReleasePath() {
            long commentId =
                    comment(postPublicId, writerMember, null, "이건 " + banned + " 입니다", true);
            assertThat(rows(commentId)).isEmpty();

            LocalDateTime before = nowKst().truncatedTo(ChronoUnit.MICROS);
            edit(commentId, writerMember, "고쳤습니다");
            LocalDateTime after = nowKst();

            List<OutboxRow> rows = rows(commentId);
            assertThat(rows).hasSize(1);
            assertPayload(rows.get(0), commentId, writerMember.getId(), before, after);
        }

        private void assertPayload(
                OutboxRow row,
                long commentId,
                long memberId,
                LocalDateTime before,
                LocalDateTime after) {
            assertThat(row.eventId())
                    .isEqualTo(PointOutboxWriter.commentCreatedEventId(commentId))
                    .hasSize(36);
            assertThat(row.eventType()).isEqualTo("COMMENT_CREATED");
            assertThat(row.payloadVersion()).isEqualTo(1);
            assertThat(row.memberId()).isEqualTo(memberId);
            assertThat(row.commentId()).isEqualTo(commentId);
            // KST 기준 시각이어야 한다. JVM 시간대가 UTC인 CI에서도 같은 값이 나와야 한다.
            assertThat(row.occurredAt()).isBetween(before, after);
            assertThat(row.status()).isEqualTo("PENDING");
            assertThat(row.attempts()).isZero();
            assertThat(row.dueAt()).isEqualTo(row.occurredAt());
            assertThat(row.createdAt()).isEqualTo(row.occurredAt());
            assertThat(row.updatedAt()).isEqualTo(row.occurredAt());
            assertThat(row.leaseUntil()).isNull();
            assertThat(row.claimToken()).isNull();
            assertThat(row.sqsMessageId()).isNull();
            assertThat(row.lastErrorCode()).isNull();
        }
    }

    @Nested
    @DisplayName("적재 대상")
    class Targets {

        @Test
        @DisplayName("비회원 댓글은 받을 계정이 없어 적재하지 않는다")
        void guestCommentWritesNothing() {
            long commentId = guestComment(postPublicId, "비회원 댓글");

            assertThat(commentRepository.findById(commentId)).isPresent();
            assertThat(rows(commentId)).isEmpty();
        }

        @Test
        @DisplayName("비회원 보류 댓글은 관리자가 공개해도 적재하지 않는다")
        void heldGuestCommentReleasedWritesNothing() {
            long commentId = guestComment(postPublicId, "비회원 " + banned);

            filterHolds.release(holdId(commentId));

            assertThat(isHeld(commentId)).isFalse();
            assertThat(rows(commentId)).isEmpty();
        }

        @Test
        @DisplayName("관리자가 쓴 댓글도 적재한다. 관리자는 금칙어 검사를 받지 않아 바로 공개된다")
        void adminCommentWritesRow() {
            long commentId = comment(postPublicId, admin, "공지 " + banned);

            assertThat(isHeld(commentId)).isFalse();
            assertThat(rows(commentId))
                    .singleElement()
                    .extracting(OutboxRow::memberId)
                    .isEqualTo(admin.getId());
        }

        @Test
        @DisplayName("답글은 부모와 별도의 행을 가진다")
        void replyHasItsOwnRow() {
            Member other = member("pr");
            long rootId = comment(postPublicId, writerMember, "루트 댓글");
            long replyId = comment(postPublicId, other, rootId, "답글입니다", false);

            assertThat(rows(rootId))
                    .singleElement()
                    .extracting(OutboxRow::memberId)
                    .isEqualTo(writerMember.getId());
            assertThat(rows(replyId))
                    .singleElement()
                    .extracting(OutboxRow::memberId)
                    .isEqualTo(other.getId());
            assertThat(rows(replyId).get(0).eventId()).isNotEqualTo(rows(rootId).get(0).eventId());
        }
    }

    @Nested
    @DisplayName("보류와 공개")
    class HoldAndRelease {

        @Test
        @DisplayName("관리자가 공개하면 한 행, 재보류 뒤 다시 공개해도 한 행이다")
        void heldCommentAccruesOnceOnAdminRelease() {
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            assertThat(rows(commentId)).isEmpty();

            filterHolds.release(holdId(commentId));
            assertThat(rows(commentId)).hasSize(1);
            OutboxRow first = rows(commentId).get(0);

            // 작성자가 다시 금칙어를 넣으면 보류되고, 관리자가 또 공개한다.
            edit(commentId, writerMember, "다시 " + banned);
            assertThat(isHeld(commentId)).isTrue();
            filterHolds.release(holdId(commentId));

            assertThat(isHeld(commentId)).isFalse();
            // 두 번째 공개는 기존 행을 바꾸지도 않는다(occurredAt이 첫 공개 그대로).
            assertThat(rows(commentId)).containsExactly(first);
        }

        @Test
        @DisplayName("작성자가 고쳐서 보류가 풀리면 한 행, 보류와 해제를 반복해도 한 행이다")
        void heldCommentAccruesOnceOnEditRelease() {
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            assertThat(rows(commentId)).isEmpty();

            edit(commentId, writerMember, "고쳤습니다");
            assertThat(isHeld(commentId)).isFalse();
            assertThat(rows(commentId)).hasSize(1);
            OutboxRow first = rows(commentId).get(0);

            edit(commentId, writerMember, "또 " + banned);
            assertThat(isHeld(commentId)).isTrue();
            edit(commentId, writerMember, "다시 고쳤습니다");

            assertThat(isHeld(commentId)).isFalse();
            assertThat(rows(commentId)).containsExactly(first);
        }

        @Test
        @DisplayName("작성자 수정 공개 뒤 관리자 공개를 거쳐도 한 행이다")
        void editReleaseThenAdminReleaseStillOneRow() {
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            edit(commentId, writerMember, "고쳤습니다");
            edit(commentId, writerMember, "또 " + banned);

            filterHolds.release(holdId(commentId));

            assertThat(rows(commentId)).hasSize(1);
        }

        @Test
        @DisplayName("보류되지 않은 댓글을 고쳐도 행이 늘지 않는다")
        void editingPublicCommentAddsNothing() {
            long commentId = comment(postPublicId, writerMember, "처음 내용");
            OutboxRow first = rows(commentId).get(0);

            edit(commentId, writerMember, "고친 내용");

            assertThat(rows(commentId)).containsExactly(first);
        }

        @Test
        @DisplayName("보류 중 작성자가 지우면 행이 없고, 그 뒤 관리자가 같은 보류를 공개하려 해도 실패하고 행이 없다")
        void heldThenDeletedByAuthorNeverAccrues() {
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            long holdId = holdId(commentId);

            commentService.deleteComment(commentId, null, new CustomUserDetails(writerMember));

            assertThat(rows(commentId)).isEmpty();
            assertThatThrownBy(() -> filterHolds.release(holdId))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.FILTER_HOLD_NOT_FOUND);
            assertThat(rows(commentId)).isEmpty();
            assertThat(isDeleted(commentId)).isTrue();
        }

        @Test
        @DisplayName("관리자가 보류 댓글을 삭제하면 행이 없고, 이어서 공개를 눌러도 실패하고 행이 없다")
        void heldThenDeletedByAdminNeverAccrues() {
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            long holdId = holdId(commentId);

            filterHolds.delete(holdId, new CustomUserDetails(admin));

            assertThat(rows(commentId)).isEmpty();
            assertThatThrownBy(() -> filterHolds.release(holdId))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.FILTER_HOLD_NOT_FOUND);
            assertThat(rows(commentId)).isEmpty();
            assertThat(isDeleted(commentId)).isTrue();
        }
    }

    @Nested
    @DisplayName("적재 플래그 전환")
    class FlagToggle {

        @Test
        @DisplayName("꺼진 동안 공개된 댓글은 켠 뒤 고쳐도 적재하지 않는다. 적립은 공개 순간에만 하고 소급하지 않는다")
        void publishedWhileOffIsNeverBackfilled() {
            enqueue(false);
            long commentId = comment(postPublicId, writerMember, "꺼진 동안 쓴 댓글");
            enqueue(true);

            edit(commentId, writerMember, "켠 뒤 고친 댓글");

            assertThat(rows(commentId)).isEmpty();
        }

        @Test
        @DisplayName("꺼진 동안 보류된 댓글이 켠 뒤 관리자 공개되면 한 행이다")
        void heldWhileOffReleasedByAdminWhileOn() {
            enqueue(false);
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            enqueue(true);

            filterHolds.release(holdId(commentId));

            assertThat(rows(commentId)).hasSize(1);
        }

        @Test
        @DisplayName("꺼진 동안 보류된 댓글이 켠 뒤 작성자 수정으로 풀리면 한 행이다")
        void heldWhileOffReleasedByEditWhileOn() {
            enqueue(false);
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            enqueue(true);

            edit(commentId, writerMember, "고쳤습니다");

            assertThat(rows(commentId)).hasSize(1);
        }

        @Test
        @DisplayName("켠 동안 보류된 댓글이 끈 뒤 공개되면 적재하지 않는다")
        void heldWhileOnReleasedWhileOff() {
            long commentId = comment(postPublicId, writerMember, "이건 " + banned + " 입니다");
            enqueue(false);

            filterHolds.release(holdId(commentId));

            assertThat(rows(commentId)).isEmpty();
        }
    }

    @Nested
    @DisplayName("부수 효과")
    class SideEffects {

        @Test
        @DisplayName("플래그를 켜도 검색 outbox, 알림, 댓글 수는 꺼진 때와 같다")
        void sideEffectsAreSameWithFlagOnAndOff() {
            enqueue(false);
            Map<String, Object> off = runScenario();
            enqueue(true);
            Map<String, Object> on = runScenario();

            assertThat(on).isEqualTo(off);
            assertThat(off.get("comment_count")).isEqualTo(3);
        }

        /** 다른 회원의 댓글(알림), 답글(알림), 보류 뒤 관리자 공개까지 한 글에서 돌리고 부수 효과를 모은다. */
        private Map<String, Object> runScenario() {
            Member owner = member("so");
            Member commenter = member("sc");
            String publicId = post(owner);
            long root = comment(publicId, commenter, "좋은 글이네요");
            long reply = comment(publicId, owner, root, "감사합니다", false);
            long held = comment(publicId, commenter, "이건 " + banned);
            filterHolds.release(holdId(held));
            List<Long> ids = List.of(root, reply, held);
            return Map.of(
                    "comment_count",
                    commentCount(publicId),
                    "search_outbox",
                    jdbc.queryForList(
                            "SELECT operation FROM search_outbox WHERE source_type = 'COMMENT'"
                                    + " AND source_id IN (?, ?, ?) ORDER BY event_id",
                            String.class,
                            ids.toArray()),
                    "owner_notifications",
                    count("SELECT COUNT(*) FROM notification WHERE receiver_id = ?", owner.getId()),
                    "commenter_notifications",
                    count(
                            "SELECT COUNT(*) FROM notification WHERE receiver_id = ?",
                            commenter.getId()));
        }
    }

    @Nested
    @DisplayName("트랜잭션")
    class Transactions {

        @Test
        @DisplayName("댓글 트랜잭션이 롤백되면 댓글도 적립 요청도 댓글 수 증가도 남지 않는다")
        void rollbackLeavesNothing() {
            Long[] commentId = new Long[1];
            transactions.executeWithoutResult(
                    status -> {
                        commentId[0] = comment(postPublicId, writerMember, "롤백될 댓글");
                        assertThat(rows(commentId[0])).hasSize(1);
                        status.setRollbackOnly();
                    });

            assertThat(commentRepository.findById(commentId[0])).isEmpty();
            assertThat(rows(commentId[0])).isEmpty();
            assertThat(commentCount(postPublicId)).isZero();
        }

        @Test
        @DisplayName("트랜잭션 밖에서 부르면 MANDATORY라 바로 실패하고 아무것도 쓰지 않는다")
        void outsideTransactionFails() {
            enqueue(false);
            long commentId = comment(postPublicId, writerMember, "밖에서 부르기");
            enqueue(true);
            var comment = commentRepository.findById(commentId).orElseThrow();

            assertThatThrownBy(() -> writer.commentCreated(comment))
                    .isInstanceOf(IllegalTransactionStateException.class);
            assertThat(rows(commentId)).isEmpty();
        }
    }

    private boolean isDeleted(long commentId) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT is_deleted FROM comment WHERE comment_id = ?",
                        Boolean.class,
                        commentId));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }
}
