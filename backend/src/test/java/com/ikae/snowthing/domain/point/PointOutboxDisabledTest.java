package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.comment.dto.CommentCreateRequest;
import com.ikae.snowthing.domain.comment.service.CommentService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.post.dto.PostCreateRequest;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.service.PostService;
import com.ikae.snowthing.global.security.CustomUserDetails;

/** 적재 플래그 기본값(꺼짐)에서는 댓글을 써도 point_outbox에 아무것도 쓰지 않는다 (IKA-130). */
@SpringBootTest
@Transactional
class PointOutboxDisabledTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MemberRepository members;
    @Autowired private PostCategoryRepository categories;
    @Autowired private PostService postService;
    @Autowired private CommentService commentService;

    @Test
    @DisplayName("플래그가 꺼져 있으면 회원 댓글과 익명 댓글을 써도 행이 없다")
    void writesNothingWhenDisabled() {
        categories
                .findByCode("FREE")
                .orElseGet(() -> categories.save(new PostCategory("자유게시판", "FREE")));
        String unique = UUID.randomUUID().toString().substring(0, 8);
        Member member =
                members.save(
                        Member.builder()
                                .email("pd-" + unique + "@example.com")
                                .nickname("pd" + unique)
                                .role(Role.ROLE_USER)
                                .build());
        CustomUserDetails details = new CustomUserDetails(member);
        String postPublicId =
                postService
                        .createPost(
                                new PostCreateRequest(
                                        "FREE", "포인트 꺼짐 글", "본문", false, null, List.of()),
                                details,
                                "203.0.113.31")
                        .publicId();

        long memberComment =
                commentService
                        .createComment(
                                postPublicId,
                                new CommentCreateRequest(null, "회원 댓글", false, null),
                                details,
                                "203.0.113.31")
                        .commentId();
        long anonymousComment =
                commentService
                        .createComment(
                                postPublicId,
                                new CommentCreateRequest(null, "익명 댓글", true, null),
                                details,
                                "203.0.113.31")
                        .commentId();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM point_outbox WHERE comment_id IN (?, ?)",
                                Integer.class,
                                memberComment,
                                anonymousComment))
                .isZero();
    }
}
