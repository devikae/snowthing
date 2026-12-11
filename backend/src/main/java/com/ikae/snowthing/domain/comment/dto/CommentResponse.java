package com.ikae.snowthing.domain.comment.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.ikae.snowthing.domain.comment.entity.Comment;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.global.util.WriterDisplayFormatter;

public record CommentResponse(
        @JsonSerialize(using = ToStringSerializer.class) Long commentId,
        @JsonSerialize(using = ToStringSerializer.class) Long postId,
        @JsonSerialize(using = ToStringSerializer.class) Long parentId,
        WriterResponse writer,
        boolean isAnonymous,
        String writerIp,
        String content,
        boolean isDeleted,
        long replyCount,
        List<CommentResponse> previewReplies,
        boolean hasMoreReplies,
        @JsonIgnore String ownerPublicId,
        boolean canEdit,
        boolean requiresPassword,
        boolean canDelete,
        boolean requiresDeletePassword,
        LocalDateTime createdAt,
        @JsonIgnore boolean moderationHeld,
        // 관리자에게만 가림 여부를 내려 준다. 일반 사용자 응답에는 이 필드가 없다 (IKA-89).
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean blinded,
        // 보는 회원이 차단한 회원의 실명 댓글이면 true. 내용은 BLOCKED_TEXT로 바꿔 보낸다 (IKA-151).
        boolean blockedWriter) {

    private static final String ANONYMOUS_NAME = "ㅇㅇ";
    public static final String DELETED_TEXT = "삭제된 댓글입니다.";
    public static final String HELD_TEXT = "임시조치된 댓글입니다.";
    public static final String BLOCKED_TEXT = "차단한 회원의 댓글입니다.";

    public CommentResponse {
        previewReplies = previewReplies == null ? List.of() : List.copyOf(previewReplies);
    }

    public record WriterResponse(String publicId, String nickname, String profileImageUrl) {}

    public static CommentResponse from(Comment comment) {
        Member member = comment.getMember();
        WriterResponse writer =
                !comment.isAnonymous() && member != null && !member.isWithdrawn()
                        ? new WriterResponse(
                                member.getPublicId(),
                                member.getNickname(),
                                member.getProfileImageUrl())
                        : null;
        return new CommentResponse(
                comment.getId(),
                comment.getPost().getId(),
                comment.getParent() == null ? null : comment.getParent().getId(),
                writer,
                comment.isAnonymous(),
                comment.isAnonymous() ? WriterDisplayFormatter.maskIp(comment.getWriterIp()) : null,
                comment.isModerationHeld()
                        ? HELD_TEXT
                        : isHiddenDeleted(comment) ? DELETED_TEXT : comment.getContent(),
                isHiddenDeleted(comment),
                0,
                List.of(),
                false,
                member == null ? null : member.getPublicId(),
                false,
                false,
                false,
                false,
                comment.getCreatedAt(),
                comment.isModerationHeld(),
                null,
                false);
    }

    /** 금칙어 보류 댓글은 작성자 본인에게만 응답하므로 평소 댓글처럼 보낸다 (IKA-96). */
    private static boolean isHiddenDeleted(Comment comment) {
        return comment.isDeleted() && !comment.isFilterHeld();
    }

    public CommentResponse withPreviewReplies(List<CommentResponse> replies) {
        return new CommentResponse(
                commentId,
                postId,
                parentId,
                writer,
                isAnonymous,
                writerIp,
                content,
                isDeleted,
                replyCount,
                replies,
                hasMoreReplies,
                ownerPublicId,
                canEdit,
                requiresPassword,
                canDelete,
                requiresDeletePassword,
                createdAt,
                moderationHeld,
                blinded,
                blockedWriter);
    }

    public CommentResponse withReplyInfo(
            long replyCount, boolean hasMoreReplies, List<CommentResponse> replies) {
        return new CommentResponse(
                commentId,
                postId,
                parentId,
                writer,
                isAnonymous,
                writerIp,
                content,
                isDeleted,
                replyCount,
                replies,
                hasMoreReplies,
                ownerPublicId,
                canEdit,
                requiresPassword,
                canDelete,
                requiresDeletePassword,
                createdAt,
                moderationHeld,
                blinded,
                blockedWriter);
    }

    public CommentResponse withViewerPermissions(String viewerPublicId, boolean admin) {
        boolean guestAnonymous = ownerPublicId == null && isAnonymous;
        boolean owner = ownerPublicId != null && ownerPublicId.equals(viewerPublicId);

        boolean editable = !isDeleted && (owner || guestAnonymous);
        boolean editPasswordRequired = editable && guestAnonymous;

        boolean deletable = !isDeleted && (admin || owner || guestAnonymous);
        boolean deletePasswordRequired = deletable && !admin && guestAnonymous;

        List<CommentResponse> visibleReplies =
                previewReplies.stream()
                        .map(reply -> reply.withViewerPermissions(viewerPublicId, admin))
                        .toList();

        return new CommentResponse(
                commentId,
                postId,
                parentId,
                writer,
                isAnonymous,
                writerIp,
                content,
                isDeleted,
                replyCount,
                visibleReplies,
                hasMoreReplies,
                ownerPublicId,
                editable,
                editPasswordRequired,
                deletable,
                deletePasswordRequired,
                createdAt,
                moderationHeld,
                admin ? moderationHeld : null,
                blockedWriter);
    }

    /**
     * 보는 회원이 차단한 회원의 댓글을 가린다 (IKA-151). 답글 미리보기에도 같이 적용한다. 익명 댓글은 가리면 차단한 회원이 쓴 댓글인지 드러나므로 그대로 둔다.
     * 수정, 삭제 권한을 정하기 전에 부른다.
     */
    public CommentResponse hideBlockedWriters(Set<String> blockedPublicIds) {
        if (blockedPublicIds.isEmpty()) {
            return this;
        }
        List<CommentResponse> replies =
                previewReplies.stream()
                        .map(reply -> reply.hideBlockedWriters(blockedPublicIds))
                        .toList();
        boolean hide =
                !isAnonymous
                        && !isDeleted
                        && ownerPublicId != null
                        && blockedPublicIds.contains(ownerPublicId);
        return new CommentResponse(
                commentId,
                postId,
                parentId,
                writer,
                isAnonymous,
                writerIp,
                hide ? BLOCKED_TEXT : content,
                isDeleted,
                replyCount,
                replies,
                hasMoreReplies,
                ownerPublicId,
                canEdit,
                requiresPassword,
                canDelete,
                requiresDeletePassword,
                createdAt,
                moderationHeld,
                blinded,
                blockedWriter || hide);
    }

    public CommentResponse withViewerPermissions(String viewerPublicId) {
        return withViewerPermissions(viewerPublicId, false);
    }

    public List<CommentResponse> children() {
        return previewReplies;
    }

    public String writerName() {
        if (!isAnonymous) {
            return (writer != null && writer.nickname() != null)
                    ? writer.nickname()
                    : ANONYMOUS_NAME;
        }
        if (writerIp == null || writerIp.isBlank()) {
            return ANONYMOUS_NAME;
        }

        String[] ip = writerIp.split("\\.");
        String shortIp = (ip.length >= 2) ? ip[0] + "." + ip[1] : writerIp;
        return ANONYMOUS_NAME + "(" + shortIp + ")";
    }
}
