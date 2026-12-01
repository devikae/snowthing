package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.admin.service.AdminCommentService;
import com.ikae.snowthing.domain.contentreport.dto.ContentReportCreateRequest;
import com.ikae.snowthing.domain.contentreport.dto.ModerationActionRequest;
import com.ikae.snowthing.domain.contentreport.entity.ModerationActionType;
import com.ikae.snowthing.domain.contentreport.entity.ReportReason;
import com.ikae.snowthing.domain.contentreport.entity.ReportTargetType;
import com.ikae.snowthing.domain.contentreport.service.ContentModerationService;
import com.ikae.snowthing.domain.contentreport.service.ContentReportService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 숨김과 삭제 경로는 적립 요청을 쓰지도 지우지도 않는다 (IKA-130, 결정 P-3 "회수하지 않음"). 숨겼다 되살리는 복구도 공개 경로로 보지 않아 새 행을 쓰지
 * 않는다. 커밋이 필요 없어 테스트 트랜잭션으로 감싸 롤백한다.
 */
@Transactional
class PointOutboxModerationPathTest extends PointOutboxTestSupport {

    @Autowired private AdminCommentService adminComments;
    @Autowired private ContentReportService reports;
    @Autowired private ContentModerationService moderation;

    private Member writerMember;
    private Member admin;
    private String postPublicId;
    private long commentId;
    private OutboxRow original;

    @BeforeEach
    void setUp() {
        writerMember = member("mw");
        admin = member("ma", Role.ROLE_ADMIN);
        postPublicId = post(writerMember);
        commentId = comment(postPublicId, writerMember, "검토 대상 댓글");
        original = rows(commentId).get(0);
    }

    @Test
    @DisplayName("관리자 블라인드와 해제는 행을 더하거나 바꾸지 않는다")
    void adminBlindAndUnblind() {
        adminComments.setBlinded(new CustomUserDetails(admin), commentId, true);
        assertThat(rows(commentId)).containsExactly(original);

        adminComments.setBlinded(new CustomUserDetails(admin), commentId, false);
        assertThat(rows(commentId)).containsExactly(original);
    }

    @Test
    @DisplayName("관리자 삭제는 행을 더하거나 지우지 않는다")
    void adminDelete() {
        adminComments.delete(new CustomUserDetails(admin), commentId);

        assertThat(rows(commentId)).containsExactly(original);
    }

    @Test
    @DisplayName("작성자 삭제는 행을 더하거나 지우지 않는다")
    void authorDelete() {
        commentService.deleteComment(commentId, null, new CustomUserDetails(writerMember));

        assertThat(rows(commentId)).containsExactly(original);
    }

    @Test
    @DisplayName("신고 임시조치, 복구, 삭제를 거쳐도 행은 처음 그대로 하나다")
    void reportHoldRestoreDelete() {
        Member reporter = member("mr");
        reports.create(
                new ContentReportCreateRequest(
                        ReportTargetType.COMMENT,
                        String.valueOf(commentId),
                        ReportReason.SPAM,
                        "광고 같아요"),
                new CustomUserDetails(reporter),
                "198.51.100.40");
        Long reportId =
                jdbc.queryForObject(
                        "SELECT content_report_id FROM content_report"
                                + " WHERE target_type = 'COMMENT' AND target_id = ?",
                        Long.class,
                        commentId);

        for (ModerationActionType action :
                List.of(
                        ModerationActionType.TEMPORARY_HOLD,
                        ModerationActionType.RESTORE,
                        ModerationActionType.DELETE)) {
            moderation.apply(
                    reportId, new ModerationActionRequest(action, 30, "메모"), admin.getEmail());
            assertThat(rows(commentId)).as(action.name()).containsExactly(original);
        }
    }
}
