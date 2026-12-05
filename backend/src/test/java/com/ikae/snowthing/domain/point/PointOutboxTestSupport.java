package com.ikae.snowthing.domain.point;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.ikae.snowthing.domain.comment.dto.CommentCreateRequest;
import com.ikae.snowthing.domain.comment.dto.CommentUpdateRequest;
import com.ikae.snowthing.domain.comment.service.CommentService;
import com.ikae.snowthing.domain.contentfilter.service.BannedWordService;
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
 * 포인트 outbox 테스트 공통 준비 (IKA-130). 적재 플래그를 켠 컨텍스트 하나를 여러 테스트 클래스가 함께 쓴다.
 *
 * <p>트랜잭션 경계를 보는 테스트가 많아 테스트 트랜잭션을 쓰지 않고 각 호출을 커밋한다. 만든 회원, 글, 댓글과 딸린 행은 tearDown에서 지운다. 금칙어는 클래스마다
 * 겹치지 않게 무작위 표식을 붙인다.
 */
@SpringBootTest(properties = {"snowthing.point.enqueue-enabled=true"})
abstract class PointOutboxTestSupport {

    static final String IP = "203.0.113.30";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired PostCategoryRepository categories;
    @Autowired PostService postService;
    @Autowired CommentService commentService;
    @Autowired BannedWordService bannedWords;
    @Autowired PointOutboxWriter writer;

    final List<Long> memberIds = Collections.synchronizedList(new ArrayList<>());
    final List<String> postPublicIds = Collections.synchronizedList(new ArrayList<>());
    final String banned = "포인트금칙" + UUID.randomUUID().toString().substring(0, 6);
    private boolean bannedWordAdded;

    @AfterEach
    void cleanUpPointFixtures() {
        enqueue(true);
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            // 테스트 트랜잭션으로 감싼 클래스는 롤백이 정리한다.
            if (bannedWordAdded) {
                bannedWords.reload();
            }
            return;
        }
        for (String publicId : postPublicIds) {
            List<Long> postIds =
                    jdbc.queryForList(
                            "SELECT post_id FROM post WHERE public_id = ?", Long.class, publicId);
            for (Long postId : postIds) {
                deletePost(postId);
            }
        }
        postPublicIds.clear();
        if (bannedWordAdded) {
            jdbc.update("DELETE FROM admin_action_log WHERE reason = ?", banned);
            jdbc.update("DELETE FROM banned_word WHERE word = ?", banned);
            bannedWords.reload();
            bannedWordAdded = false;
        }
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM point_outbox WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM notification WHERE receiver_id = ?", memberId);
            jdbc.update("DELETE FROM admin_action_log WHERE actor_member_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
        memberIds.clear();
    }

    private void deletePost(Long postId) {
        List<Long> commentIds =
                jdbc.queryForList(
                        "SELECT comment_id FROM comment WHERE post_id = ?", Long.class, postId);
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
        jdbc.update("DELETE FROM notification WHERE post_id = ?", postId);
        jdbc.update("DELETE FROM comment WHERE post_id = ? AND parent_id IS NOT NULL", postId);
        jdbc.update("DELETE FROM comment WHERE post_id = ?", postId);
        jdbc.update("DELETE FROM post WHERE post_id = ?", postId);
    }

    /** 적재 플래그를 바꾼다. 운영에서는 재시작으로만 바뀌는 값이라 테스트에서만 필드를 직접 고친다. */
    void enqueue(boolean enabled) {
        Object target = AopTestUtils.getTargetObject(writer);
        ReflectionTestUtils.setField(target, "enqueueEnabled", enabled);
    }

    void addBannedWord() {
        bannedWords.create(banned);
        bannedWordAdded = true;
    }

    Member member(String prefix) {
        return member(prefix, Role.ROLE_USER);
    }

    Member member(String prefix, Role role) {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Member saved =
                members.save(
                        Member.builder()
                                .email(prefix + "-" + unique + "@example.com")
                                .nickname(prefix + unique)
                                .role(role)
                                .build());
        memberIds.add(saved.getId());
        return saved;
    }

    String post(Member owner) {
        categories
                .findByCode("FREE")
                .orElseGet(() -> categories.save(new PostCategory("자유게시판", "FREE")));
        String publicId =
                postService
                        .createPost(
                                new PostCreateRequest(
                                        "FREE", "포인트 시험 글", "본문", false, null, List.of()),
                                new CustomUserDetails(owner),
                                IP)
                        .publicId();
        postPublicIds.add(publicId);
        return publicId;
    }

    long comment(String postPublicId, Member writer, String content) {
        return comment(postPublicId, writer, null, content, false);
    }

    long comment(
            String postPublicId, Member writer, Long parentId, String content, boolean anonymous) {
        return commentService
                .createComment(
                        postPublicId,
                        new CommentCreateRequest(parentId, content, anonymous, null),
                        writer == null ? null : new CustomUserDetails(writer),
                        IP)
                .commentId();
    }

    long guestComment(String postPublicId, String content) {
        return commentService
                .createComment(
                        postPublicId,
                        new CommentCreateRequest(null, content, true, "1234"),
                        null,
                        IP)
                .commentId();
    }

    void edit(long commentId, Member writer, String content) {
        commentService.updateComment(
                commentId, new CommentUpdateRequest(content, null), new CustomUserDetails(writer));
    }

    long holdId(long commentId) {
        return jdbc.queryForObject(
                "SELECT content_filter_hold_id FROM content_filter_hold"
                        + " WHERE target_type = 'COMMENT' AND target_id = ?",
                Long.class,
                commentId);
    }

    boolean isHeld(long commentId) {
        Integer count =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM content_filter_hold"
                                + " WHERE target_type = 'COMMENT' AND target_id = ?",
                        Integer.class,
                        commentId);
        return count != null && count > 0;
    }

    int commentCount(String postPublicId) {
        return jdbc.queryForObject(
                "SELECT comment_count FROM post WHERE public_id = ?", Integer.class, postPublicId);
    }

    List<OutboxRow> rows(long commentId) {
        return jdbc.query(
                "SELECT * FROM point_outbox WHERE comment_id = ? ORDER BY outbox_id",
                (rs, rowNum) ->
                        new OutboxRow(
                                rs.getString("event_id"),
                                rs.getString("event_type"),
                                rs.getLong("member_id"),
                                rs.getLong("comment_id"),
                                rs.getObject("occurred_at", LocalDateTime.class),
                                rs.getInt("payload_version"),
                                rs.getString("status"),
                                rs.getInt("attempts"),
                                rs.getObject("due_at", LocalDateTime.class),
                                rs.getObject("lease_until", LocalDateTime.class),
                                rs.getString("claim_token"),
                                rs.getString("sqs_message_id"),
                                rs.getString("last_error_code"),
                                rs.getObject("created_at", LocalDateTime.class),
                                rs.getObject("updated_at", LocalDateTime.class)),
                commentId);
    }

    static LocalDateTime nowKst() {
        return LocalDateTime.now(KST);
    }

    record OutboxRow(
            String eventId,
            String eventType,
            long memberId,
            long commentId,
            LocalDateTime occurredAt,
            int payloadVersion,
            String status,
            int attempts,
            LocalDateTime dueAt,
            LocalDateTime leaseUntil,
            String claimToken,
            String sqsMessageId,
            String lastErrorCode,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {}
}
