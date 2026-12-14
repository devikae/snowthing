package com.ikae.snowthing.domain.member;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.comment.dto.CommentCreateRequest;
import com.ikae.snowthing.domain.comment.dto.CommentResponse;
import com.ikae.snowthing.domain.comment.dto.PostCommentListResponse;
import com.ikae.snowthing.domain.comment.service.CommentService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.service.MemberBlockService;
import com.ikae.snowthing.domain.post.dto.PostCreateRequest;
import com.ikae.snowthing.domain.post.dto.PostListResponse;
import com.ikae.snowthing.domain.post.dto.PostResponse;
import com.ikae.snowthing.domain.post.dto.PostSearchRequest;
import com.ikae.snowthing.domain.post.dto.PostViewType;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.service.PostService;
import com.ikae.snowthing.global.security.CustomUserDetails;

/** 차단한 회원의 글은 목록에서 빠지고 댓글은 가려진다 (IKA-151, 앱 심사 1.2). 익명 글과 댓글은 작성자가 드러나지 않게 그대로 둔다. */
@SpringBootTest
@Transactional
class BlockedMemberContentIntegrationTest {

    @Autowired private MemberBlockService blocks;
    @Autowired private MemberRepository memberRepository;
    @Autowired private PostCategoryRepository categoryRepository;
    @Autowired private PostService postService;
    @Autowired private CommentService commentService;
    @Autowired private JdbcTemplate jdbc;

    private CustomUserDetails viewer;
    private CustomUserDetails blockedWriter;
    private CustomUserDetails otherWriter;

    @BeforeEach
    void setUp() {
        categoryRepository
                .findByCode("FREE")
                .orElseGet(
                        () ->
                                categoryRepository.save(
                                        PostCategory.builder().name("자유게시판").code("FREE").build()));
        viewer = new CustomUserDetails(saveMember("blk-viewer"));
        blockedWriter = new CustomUserDetails(saveMember("blk-writer"));
        otherWriter = new CustomUserDetails(saveMember("blk-other"));
        blocks.block(viewer, blockedWriter.getPublicId());
    }

    @Test
    @DisplayName("차단한 회원의 실명 글은 목록(쪽 번호, 커서)에서 빠지고 익명 글과 다른 회원 글은 남는다")
    void blockedWritersPostsAreHiddenFromLists() {
        PostResponse blockedPost = createPost(blockedWriter, "차단된 회원 글");
        PostResponse anonymousPost = createPost(blockedWriter, "차단된 회원 익명 글");
        jdbc.update(
                "UPDATE post SET is_anonymous = TRUE WHERE public_id = ?",
                anonymousPost.publicId());
        PostResponse otherPost = createPost(otherWriter, "다른 회원 글");

        List<String> offsetIds =
                postService.searchPostsByOffset(request(1, null), viewer).content().stream()
                        .map(PostListResponse::publicId)
                        .toList();
        List<String> cursorIds =
                postService.searchPostsByCursor(request(null, null), viewer).content().stream()
                        .map(PostListResponse::publicId)
                        .toList();

        assertThat(offsetIds)
                .contains(anonymousPost.publicId(), otherPost.publicId())
                .doesNotContain(blockedPost.publicId());
        assertThat(cursorIds)
                .contains(anonymousPost.publicId(), otherPost.publicId())
                .doesNotContain(blockedPost.publicId());
    }

    @Test
    @DisplayName("차단하지 않은 회원과 비회원에게는 그 글이 그대로 보인다")
    void othersStillSeeThePost() {
        PostResponse blockedPost = createPost(blockedWriter, "차단된 회원 글");

        assertThat(publicIds(postService.searchPostsByOffset(request(1, null), otherWriter)))
                .contains(blockedPost.publicId());
        assertThat(publicIds(postService.searchPostsByOffset(request(1, null), null)))
                .contains(blockedPost.publicId());
    }

    @Test
    @DisplayName("차단한 회원의 댓글과 답글 미리보기, 답글 목록은 내용이 가려지고 익명 댓글은 그대로다")
    void blockedWritersCommentsAreMasked() {
        PostResponse post = createPost(otherWriter, "댓글 달릴 글");
        CommentResponse blockedRoot = comment(post, blockedWriter, "차단된 회원 댓글", null);
        CommentResponse otherRoot = comment(post, otherWriter, "다른 회원 댓글", null);
        CommentResponse blockedReply =
                comment(post, blockedWriter, "차단된 회원 답글", otherRoot.commentId());
        CommentResponse anonymousRoot = comment(post, blockedWriter, "차단된 회원 익명 댓글", null);
        jdbc.update(
                "UPDATE comment SET is_anonymous = TRUE WHERE comment_id = ?",
                anonymousRoot.commentId());

        PostCommentListResponse forViewer =
                commentService.getCommentsByPost(post.publicId(), null, 20, viewer);

        CommentResponse maskedRoot = find(forViewer.comments(), blockedRoot.commentId());
        assertThat(maskedRoot.content()).isEqualTo(CommentResponse.BLOCKED_TEXT);
        assertThat(maskedRoot.blockedWriter()).isTrue();
        assertThat(maskedRoot.canEdit()).isFalse();

        CommentResponse visibleRoot = find(forViewer.comments(), otherRoot.commentId());
        assertThat(visibleRoot.content()).isEqualTo("다른 회원 댓글");
        assertThat(visibleRoot.blockedWriter()).isFalse();
        CommentResponse maskedPreview =
                find(visibleRoot.previewReplies(), blockedReply.commentId());
        assertThat(maskedPreview.content()).isEqualTo(CommentResponse.BLOCKED_TEXT);

        assertThat(find(forViewer.comments(), anonymousRoot.commentId()).content())
                .isEqualTo("차단된 회원 익명 댓글");

        CommentResponse maskedReply =
                find(
                        commentService
                                .getCommentReplies(otherRoot.commentId(), null, 20, viewer)
                                .replies(),
                        blockedReply.commentId());
        assertThat(maskedReply.content()).isEqualTo(CommentResponse.BLOCKED_TEXT);

        PostCommentListResponse forGuest =
                commentService.getCommentsByPost(post.publicId(), null, 20, null);
        assertThat(find(forGuest.comments(), blockedRoot.commentId()).content())
                .isEqualTo("차단된 회원 댓글");
    }

    private static List<String> publicIds(
            com.ikae.snowthing.global.common.dto.CursorPageResponse<PostListResponse> page) {
        return page.content().stream().map(PostListResponse::publicId).toList();
    }

    private static CommentResponse find(List<CommentResponse> comments, Long commentId) {
        return comments.stream()
                .filter(comment -> comment.commentId().equals(commentId))
                .findFirst()
                .orElseThrow();
    }

    private static PostSearchRequest request(Integer page, String cursor) {
        return new PostSearchRequest(
                "FREE", null, null, null, PostViewType.DEFAULT, page, cursor, 50);
    }

    private PostResponse createPost(CustomUserDetails writer, String title) {
        return postService.createPost(
                PostCreateRequest.builder()
                        .categoryCode("FREE")
                        .title(title)
                        .content("본문")
                        .isAnonymous(false)
                        .build(),
                writer,
                "127.0.0.1");
    }

    private CommentResponse comment(
            PostResponse post, CustomUserDetails writer, String content, Long parentId) {
        return commentService.createComment(
                post.publicId(),
                CommentCreateRequest.builder()
                        .parentId(parentId)
                        .content(content)
                        .isAnonymous(false)
                        .build(),
                writer,
                "211.234.10.20");
    }

    private Member saveMember(String prefix) {
        String unique = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        return memberRepository.save(
                Member.builder()
                        .email(unique + "@example.com")
                        .nickname(unique)
                        .role(Role.ROLE_USER)
                        .build());
    }
}
