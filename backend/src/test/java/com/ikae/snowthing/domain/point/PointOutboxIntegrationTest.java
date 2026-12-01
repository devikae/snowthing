package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.comment.dto.CommentCreateRequest;
import com.ikae.snowthing.domain.comment.dto.CommentUpdateRequest;
import com.ikae.snowthing.domain.comment.repository.CommentRepository;
import com.ikae.snowthing.domain.comment.service.CommentService;
import com.ikae.snowthing.domain.contentfilter.service.BannedWordService;
import com.ikae.snowthing.domain.contentfilter.service.FilterHoldAdminService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;
import com.ikae.snowthing.domain.post.dto.PostCreateRequest;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.service.PostService;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 포인트 적립 요청 outbox 통합 테스트 (IKA-130, 적재 플래그 켜짐). 실제 MySQL에서 댓글 서비스와 보류 공개 서비스를 거친다.
 *
 * <p>트랜잭션 경계를 검증하므로 테스트 트랜잭션을 쓰지 않고 각 호출을 커밋한다. 만든 행은 tearDown에서 지운다.
 */
@SpringBootTest(properties = {"snowthing.point.enqueue-enabled=true"})
class PointOutboxIntegrationTest {

    private static final String IP = "203.0.113.30";
    private static final String BANNED = "포인트시험금칙어";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private MemberRepository members;
    @Autowired private PostCategoryRepository categories;
    @Autowired private PostService postService;
    @Autowired private CommentService commentService;
    @Autowired private CommentRepository commentRepository;
    @Autowired private FilterHoldAdminService filterHolds;
    @Autowired private BannedWordService bannedWords;
    @Autowired private PointOutboxWriter writer;

    private final List<Long> memberIds = new ArrayList<>();
    private Member writerMember;
    private CustomUserDetails writerDetails;
    private String postPublicId;

    @BeforeEach
    void setUp() {
        categories
                .findByCode("FREE")
                .orElseGet(() -> categories.save(new PostCategory("자유게시판", "FREE")));
        writerMember = member("pw");
        writerDetails = new CustomUserDetails(writerMember);
        postPublicId =
                postService
                        .createPost(
                                new PostCreateRequest(
                                        "FREE", "포인트 시험 글", "본문", false, null, List.of()),
                                writerDetails,
                                IP)
                        .publicId();
        bannedWords.create(BANNED);
    }

    @AfterEach
    void tearDown() {
        Long postId =
                jdbc.queryForObject(
                        "SELECT post_id FROM post WHERE public_id = ?", Long.class, postPublicId);
        List<Long> commentIds =
                jdbc.queryForList(
                        "SELECT comment_id FROM comment WHERE post_id = ?", Long.class, postId);
        jdbc.update("DELETE FROM point_outbox WHERE member_id = ?", writerMember.getId());
        for (Long commentId : commentIds) {
            jdbc.update("DELETE FROM point_outbox WHERE comment_id = ?", commentId);
            jdbc.update(
                    "DELETE FROM search_outbox WHERE source_type = 'COMMENT' AND source_id = ?",
                    commentId);
            jdbc.update(
                    "DELETE FROM admin_action_log WHERE target_type = 'COMMENT' AND target_id = ?",
                    String.valueOf(commentId));
        }
        jdbc.update(
                "DELETE FROM search_outbox WHERE source_type = 'POST' AND source_id = ?", postId);
        jdbc.update("DELETE FROM content_filter_hold WHERE post_id = ?", postId);
        jdbc.update("DELETE FROM comment WHERE post_id = ?", postId);
        jdbc.update("DELETE FROM post WHERE post_id = ?", postId);
        jdbc.update("DELETE FROM admin_action_log WHERE reason = ?", BANNED);
        jdbc.update("DELETE FROM banned_word WHERE word = ?", BANNED);
        bannedWords.reload();
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM notification WHERE receiver_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
        memberIds.clear();
    }

    @Test
    @DisplayName("회원 댓글: 같은 트랜잭션에서 PENDING 한 행을 쓰고 eventId는 댓글에서 정해진다")
    void memberCommentWritesOneRow() {
        long commentId = comment("오늘 설질 좋네요", false, writerDetails);

        List<Map<String, Object>> rows = rows(commentId);
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.get(0);
        assertThat(row.get("event_id"))
                .isEqualTo(PointOutboxWriter.commentCreatedEventId(commentId));
        assertThat(row.get("event_type")).isEqualTo("COMMENT_CREATED");
        assertThat(row.get("member_id")).isEqualTo(writerMember.getId());
        assertThat(row.get("payload_version")).isEqualTo(1);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(0);
    }

    @Test
    @DisplayName("회원이 쓴 익명 댓글도 적재한다")
    void anonymousMemberCommentWritesRow() {
        long commentId = comment("익명으로 남겨요", true, writerDetails);

        assertThat(rows(commentId)).hasSize(1);
        assertThat(rows(commentId).get(0).get("member_id")).isEqualTo(writerMember.getId());
    }

    @Test
    @DisplayName("비회원 댓글은 받을 계정이 없어 적재하지 않는다")
    void guestCommentWritesNothing() {
        long commentId =
                commentService
                        .createComment(
                                postPublicId,
                                new CommentCreateRequest(null, "비회원 댓글", true, "1234"),
                                null,
                                IP)
                        .commentId();

        assertThat(commentRepository.findById(commentId)).isPresent();
        assertThat(rows(commentId)).isEmpty();
    }

    @Test
    @DisplayName("보류 댓글은 적재하지 않고, 관리자가 공개하면 한 행, 재보류 뒤 다시 공개해도 한 행이다")
    void heldCommentAccruesOnceOnAdminRelease() {
        long commentId = comment("이건 " + BANNED + " 입니다", false, writerDetails);
        assertThat(rows(commentId)).isEmpty();

        filterHolds.release(holdId(commentId));
        assertThat(rows(commentId)).hasSize(1);

        // 작성자가 다시 금칙어를 넣으면 보류되고, 관리자가 또 공개한다.
        edit(commentId, "다시 " + BANNED);
        assertThat(isHeld(commentId)).isTrue();
        filterHolds.release(holdId(commentId));

        assertThat(isHeld(commentId)).isFalse();
        assertThat(rows(commentId)).hasSize(1);
    }

    @Test
    @DisplayName("작성자가 고쳐서 보류가 풀리면 한 행, 보류와 해제를 반복해도 한 행이다")
    void heldCommentAccruesOnceOnEditRelease() {
        long commentId = comment("이건 " + BANNED + " 입니다", false, writerDetails);
        assertThat(rows(commentId)).isEmpty();

        edit(commentId, "고쳤습니다");
        assertThat(isHeld(commentId)).isFalse();
        assertThat(rows(commentId)).hasSize(1);
        String firstEventId = (String) rows(commentId).get(0).get("event_id");

        edit(commentId, "또 " + BANNED);
        assertThat(isHeld(commentId)).isTrue();
        edit(commentId, "다시 고쳤습니다");

        assertThat(isHeld(commentId)).isFalse();
        assertThat(rows(commentId)).hasSize(1);
        assertThat(rows(commentId).get(0).get("event_id")).isEqualTo(firstEventId);
    }

    @Test
    @DisplayName("보류되지 않은 댓글을 고쳐도 행이 늘지 않는다")
    void editingPublicCommentAddsNothing() {
        long commentId = comment("처음 내용", false, writerDetails);

        edit(commentId, "고친 내용");

        assertThat(rows(commentId)).hasSize(1);
    }

    @Test
    @DisplayName("댓글 트랜잭션이 롤백되면 댓글도 적립 요청도 남지 않는다")
    void rollbackLeavesNothing() {
        Long[] commentId = new Long[1];
        transactions.executeWithoutResult(
                status -> {
                    commentId[0] = comment("롤백될 댓글", false, writerDetails);
                    assertThat(rows(commentId[0])).hasSize(1);
                    status.setRollbackOnly();
                });

        assertThat(commentRepository.findById(commentId[0])).isEmpty();
        assertThat(rows(commentId[0])).isEmpty();
    }

    @Test
    @DisplayName("트랜잭션 밖에서 부르면 MANDATORY라 바로 실패한다")
    void outsideTransactionFails() {
        long commentId = comment("밖에서 부르기", false, writerDetails);
        var comment = commentRepository.findById(commentId).orElseThrow();

        assertThatThrownBy(() -> writer.commentCreated(comment))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private long comment(String content, boolean anonymous, CustomUserDetails details) {
        return commentService
                .createComment(
                        postPublicId,
                        new CommentCreateRequest(null, content, anonymous, null),
                        details,
                        IP)
                .commentId();
    }

    private void edit(long commentId, String content) {
        commentService.updateComment(
                commentId, new CommentUpdateRequest(content, null), writerDetails);
    }

    private long holdId(long commentId) {
        return jdbc.queryForObject(
                "SELECT content_filter_hold_id FROM content_filter_hold"
                        + " WHERE target_type = 'COMMENT' AND target_id = ?",
                Long.class,
                commentId);
    }

    private boolean isHeld(long commentId) {
        Integer count =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM content_filter_hold"
                                + " WHERE target_type = 'COMMENT' AND target_id = ?",
                        Integer.class,
                        commentId);
        return count != null && count > 0;
    }

    private List<Map<String, Object>> rows(long commentId) {
        return jdbc.queryForList("SELECT * FROM point_outbox WHERE comment_id = ?", commentId);
    }

    private Member member(String prefix) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Member saved =
                members.save(
                        Member.builder()
                                .email(prefix + "-" + unique + "@example.com")
                                .nickname(prefix + unique)
                                .role(Role.ROLE_USER)
                                .build());
        memberIds.add(saved.getId());
        return saved;
    }
}
