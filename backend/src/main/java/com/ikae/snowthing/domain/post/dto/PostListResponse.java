package com.ikae.snowthing.domain.post.dto;

import java.time.LocalDateTime;

import com.ikae.snowthing.domain.post.entity.Post;
import com.ikae.snowthing.domain.post.entity.PostStatus;
import com.ikae.snowthing.global.util.WriterDisplayFormatter;

public record PostListResponse(
        String publicId,
        String categoryName,
        String categoryCode,
        String title,
        String writerNickname,
        String writerProfileImageUrl,
        // 전신 카드 팝업용. 익명 글이면 null이라 작성자를 특정할 수 없다.
        String writerPublicId,
        String thumbnailImageUrl,
        boolean hasImage,
        int viewCount,
        int commentCount,
        int likeCount,
        int dislikeCount,
        PostStatus status,
        boolean isDeleted,
        LocalDateTime createdAt,
        Boolean answered) {
    public static PostListResponse from(Post post) {
        String writerNickname =
                WriterDisplayFormatter.format(
                        post.isAnonymous(), post.getMember(), post.getWriterIp());

        String thumbnailUrl =
                post.getImages().isEmpty() ? null : post.getImages().get(0).getImageUrl();

        return new PostListResponse(
                post.getPublicId(),
                post.getCategory().getName(),
                post.getCategory().getCode(),
                post.isDeleted() ? "[삭제된 게시글입니다]" : post.getTitle(),
                writerNickname,
                !post.isAnonymous() && post.getMember() != null
                        ? post.getMember().getProfileImageUrl()
                        : null,
                !post.isAnonymous() && post.getMember() != null
                        ? post.getMember().getPublicId()
                        : null,
                thumbnailUrl,
                post.isHasImage(),
                post.getViewCount(),
                post.getCommentCount(),
                post.getLikeCount(),
                post.getDislikeCount(),
                post.getStatus(),
                post.isDeleted(),
                post.getCreatedAt(),
                null);
    }

    public PostListResponse withThumbnailImageUrl(String resolvedThumbnailImageUrl) {
        return new PostListResponse(
                publicId,
                categoryName,
                categoryCode,
                title,
                writerNickname,
                writerProfileImageUrl,
                writerPublicId,
                resolvedThumbnailImageUrl,
                hasImage,
                viewCount,
                commentCount,
                likeCount,
                dislikeCount,
                status,
                isDeleted,
                createdAt,
                answered);
    }

    /** 1:1 문의 목록에서만 채운다. 관리자 댓글이 하나라도 있으면 답변 완료다. */
    public PostListResponse withAnswered(Boolean resolvedAnswered) {
        return new PostListResponse(
                publicId,
                categoryName,
                categoryCode,
                title,
                writerNickname,
                writerProfileImageUrl,
                writerPublicId,
                thumbnailImageUrl,
                hasImage,
                viewCount,
                commentCount,
                likeCount,
                dislikeCount,
                status,
                isDeleted,
                createdAt,
                resolvedAnswered);
    }
}
