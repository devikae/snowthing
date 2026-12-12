package com.ikae.snowthing.domain.market.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.ikae.snowthing.domain.admin.log.AdminActionLogger;
import com.ikae.snowthing.domain.admin.log.AdminActionType;
import com.ikae.snowthing.domain.admin.log.AdminTargetType;
import com.ikae.snowthing.domain.image.service.ImageUrlResolver;
import com.ikae.snowthing.domain.market.dto.*;
import com.ikae.snowthing.domain.market.entity.*;
import com.ikae.snowthing.domain.market.repository.MarketCategoryRepository;
import com.ikae.snowthing.domain.market.repository.MarketListingRepository;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.moderation.service.ModerationEnqueuer;
import com.ikae.snowthing.domain.post.entity.Post;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.entity.PostImage;
import com.ikae.snowthing.domain.post.entity.PostStatus;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.repository.PostImageRepository;
import com.ikae.snowthing.domain.post.repository.PostRepository;
import com.ikae.snowthing.domain.post.service.InquiryAccess;
import com.ikae.snowthing.global.common.dto.CursorPageResponse;
import com.ikae.snowthing.global.common.dto.CursorPageResponse.PageInfo;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.BotDelegatedUserDetails;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.util.MarkdownBodySanitizer;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MarketListingService {

    private static final String MARKET_POST_CATEGORY_CODE = "MARKET";
    private static final String DEFAULT_WRITER_IP = "127.0.0.1";
    private static final String ORIGINAL_IMAGE_PREFIX = "public/posts/originals/";
    private static final int FIRST_IMAGE_SORT_ORDER = 1;
    private static final int MAX_IMAGES = 10;
    private static final int MAX_PAGE = 100;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int PREVIEW_LIMIT = 4;

    private final MarketListingRepository marketListingRepository;
    private final MarketCategoryRepository marketCategoryRepository;
    private final PostRepository postRepository;
    private final PostCategoryRepository postCategoryRepository;
    private final PostImageRepository postImageRepository;
    private final MemberRepository memberRepository;
    private final ImageUrlResolver imageUrlResolver;
    private final com.ikae.snowthing.domain.image.service.PostImageLifecycleService imageLifecycle;
    private final com.ikae.snowthing.domain.image.service.MarketThumbnailService marketThumbnails;
    private final com.ikae.snowthing.domain.search.service.SearchOutboxWriter searchOutbox;
    private final AdminActionLogger actionLogger;
    private final ModerationEnqueuer moderation;

    public MarketCategoryListResponse getCategories() {
        return new MarketCategoryListResponse(
                marketCategoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc().stream()
                        .map(MarketCategoryResponse::from)
                        .toList());
    }

    public MarketPreviewResponse getPreview() {
        List<MarketListing> listings = marketListingRepository.findLatestVisible(PREVIEW_LIMIT);
        Map<Long, String> thumbnails = findThumbnailUrls(listings);
        return new MarketPreviewResponse(
                listings.stream()
                        .map(
                                listing ->
                                        new MarketPreviewResponse.Item(
                                                listing.getPost().getPublicId(),
                                                listing.getPost().getTitle(),
                                                thumbnails.get(listing.getPost().getId())))
                        .toList());
    }

    public CursorPageResponse<MarketListingSummaryResponse> search(
            int page,
            int size,
            String keyword,
            String categoryCode,
            ProductCondition productCondition,
            TradeStatus tradeStatus,
            boolean includeSold) {
        validatePage(page, size);
        Page<MarketListing> result =
                marketListingRepository.search(
                        keyword,
                        categoryCode,
                        productCondition,
                        tradeStatus,
                        includeSold,
                        PageRequest.of(page - 1, size));
        Map<Long, String> thumbnails = findThumbnailUrls(result.getContent());
        List<MarketListingSummaryResponse> content =
                result.getContent().stream()
                        .map(
                                listing ->
                                        toSummary(
                                                listing, thumbnails.get(listing.getPost().getId())))
                        .toList();
        return new CursorPageResponse<>(
                content,
                PageInfo.ofOffset(
                        page,
                        result.getTotalPages(),
                        result.getTotalElements(),
                        result.hasNext(),
                        size));
    }

    @Transactional
    public MarketListingCreateResponse create(
            MarketListingCreateRequest request, CustomUserDetails userDetails, String clientIp) {
        Member member = requireMember(userDetails);
        MarketCategory category = requireActiveCategory(request.categoryCode());
        PostCategory postCategory =
                postCategoryRepository
                        .findByCode(MARKET_POST_CATEGORY_CODE)
                        .orElseThrow(() -> new CustomException(ErrorCode.POST_CATEGORY_NOT_FOUND));
        // 본문은 화면에서 HTML로 그려진다. 저장 전에 위험한 태그와 주소를 글자로 바꾼다.
        String content = MarkdownBodySanitizer.sanitize(request.content());
        imageLifecycle.rejectNewInlineImages(content, null);
        imageLifecycle.protectAll(request.imageUrls(), content, userDetails.getUsername());
        List<PostImage> images = toPostImages(request.imageUrls());

        Post post =
                Post.builder()
                        .member(member)
                        .category(postCategory)
                        .title(request.title().trim())
                        .content(content)
                        .writerIp(resolveWriterIp(clientIp))
                        .isAnonymous(false)
                        .hasImage(!images.isEmpty())
                        .build();
        post.replaceImages(images);
        post.replaceContentImageKeys(imageLifecycle.collectKeys(List.of(), content));
        postRepository.save(post);
        searchOutbox.postChanged(post);
        moderation.marketWritten(post);
        marketThumbnails.queue(post.getPublicId(), representativeImage(images, content));

        MarketListing listing =
                MarketListing.builder()
                        .post(post)
                        .category(category)
                        .productCondition(request.productCondition())
                        .transactionMethod(request.transactionMethod())
                        .price(request.price())
                        .negotiable(request.negotiable())
                        .free(request.free())
                        .contact(request.contact())
                        .build();
        return MarketListingCreateResponse.from(marketListingRepository.save(listing));
    }

    /** 조회수를 올리지 않는다. 숨김, 삭제된 글은 상세와 같은 예외로 막는다. */
    public MarketSharePreviewResponse getSharePreview(String publicId) {
        MarketListing listing = findVisible(publicId);
        Post post = listing.getPost();
        return new MarketSharePreviewResponse(
                post.getTitle(),
                listing.getPrice(),
                listing.isNegotiable(),
                listing.isFree(),
                listing.getTradeStatus(),
                findThumbnailUrls(List.of(listing)).get(post.getId()));
    }

    @Transactional
    public MarketListingDetailResponse getDetail(
            String publicId, CustomUserDetails userDetails, boolean increaseViewCount) {
        // 비회원 열람 허용 여부는 컨트롤러에서 관리자 설정으로 확인한다.
        if (userDetails != null) {
            requireMember(userDetails);
        }
        MarketListing listing = findDetailVisibleTo(publicId, userDetails);
        Post post = listing.getPost();
        List<String> images =
                postImageRepository.findByPostIdOrderBySortOrderAsc(post.getId()).stream()
                        .map(PostImage::getImageUrl)
                        .map(imageUrlResolver::toPublicUrl)
                        .toList();
        int viewCount = post.getViewCount();
        if (increaseViewCount) {
            postRepository.increaseViewCount(post.getId());
            viewCount++;
        }
        boolean delegated = userDetails instanceof BotDelegatedUserDetails;
        boolean writer = !delegated && isWriter(post, userDetails);
        return toDetail(
                listing,
                images,
                viewCount,
                writer,
                !delegated && (writer || isAdmin(userDetails)),
                !delegated);
    }

    @Transactional
    public MarketListingUpdateResponse update(
            String publicId, MarketListingUpdateRequest request, CustomUserDetails userDetails) {
        MarketListing listing = findForUpdate(publicId);
        validateWriter(listing.getPost(), userDetails);
        validateVersion(listing, request.version());
        // 본문은 화면에서 HTML로 그려진다. 저장 전에 위험한 태그와 주소를 글자로 바꾼다.
        String content = MarkdownBodySanitizer.sanitize(request.content());
        imageLifecycle.rejectNewInlineImages(content, listing.getPost().getContent());
        imageLifecycle.protectAll(request.imageUrls(), content, userDetails.getUsername());
        MarketCategory category = requireActiveCategory(request.categoryCode());
        List<PostImage> images = toPostImages(request.imageUrls());

        listing.getPost().update(request.title().trim(), content, listing.getPost().getCategory());
        listing.getPost().replaceImages(images);
        listing.getPost().replaceContentImageKeys(imageLifecycle.collectKeys(List.of(), content));
        listing.update(
                category,
                request.productCondition(),
                request.transactionMethod(),
                request.price(),
                request.negotiable(),
                request.free(),
                request.contact());
        marketListingRepository.flush();
        searchOutbox.postChanged(listing.getPost());
        moderation.marketWritten(listing.getPost());
        marketThumbnails.queue(
                listing.getPost().getPublicId(), representativeImage(images, content));
        return new MarketListingUpdateResponse(
                publicId, listing.getVersion(), listing.getUpdatedAt());
    }

    @Transactional
    public MarketTradeStatusUpdateResponse updateTradeStatus(
            String publicId,
            MarketTradeStatusUpdateRequest request,
            CustomUserDetails userDetails) {
        MarketListing listing =
                marketListingRepository
                        .findForTradeStatusUpdateByPostPublicId(publicId)
                        .orElseThrow(() -> new CustomException(ErrorCode.MARKET_LISTING_NOT_FOUND));
        validateVisible(listing);
        validateWriter(listing.getPost(), userDetails);
        validateVersion(listing, request.version());
        listing.changeTradeStatus(request.tradeStatus());
        marketListingRepository.flush();
        return new MarketTradeStatusUpdateResponse(
                publicId, listing.getTradeStatus(), listing.getVersion(), listing.getUpdatedAt());
    }

    @Transactional
    public void delete(String publicId, CustomUserDetails userDetails) {
        MarketListing listing =
                marketListingRepository
                        .findForUpdateByPostPublicId(publicId)
                        .orElseThrow(() -> new CustomException(ErrorCode.MARKET_LISTING_NOT_FOUND));
        if (!isWriter(listing.getPost(), userDetails) && !isAdmin(userDetails)) {
            throw new CustomException(ErrorCode.ACCESS_DENIED);
        }
        listing.getPost().softDelete();
        imageLifecycle.releasePostImages(listing.getPost());
        searchOutbox.postChanged(listing.getPost());
    }

    @Transactional
    public void updateModerationStatus(
            String publicId, PostStatus status, CustomUserDetails userDetails) {
        if (!isAdmin(userDetails)
                || (status != PostStatus.NORMAL
                        && status != PostStatus.HIDDEN
                        && status != PostStatus.BLOCKED)) {
            throw new CustomException(ErrorCode.ACCESS_DENIED);
        }
        MarketListing listing =
                marketListingRepository
                        .findForUpdateByPostPublicId(publicId)
                        .orElseThrow(() -> new CustomException(ErrorCode.MARKET_LISTING_NOT_FOUND));
        if (listing.getPost().getStatus() == PostStatus.TEMPORARY_HOLD) {
            throw new CustomException(ErrorCode.CONTENT_REPORT_ACTION_INVALID);
        }
        PostStatus previous = listing.getPost().getStatus();
        listing.getPost().changeStatus(status);
        searchOutbox.postChanged(listing.getPost());
        if (previous != status) {
            actionLogger.record(
                    AdminActionType.MARKET_MODERATION,
                    AdminTargetType.POST,
                    publicId,
                    previous + " -> " + status);
        }
    }

    private MarketListingSummaryResponse toSummary(
            MarketListing listing, String thumbnailImageUrl) {
        Post post = listing.getPost();
        Member seller = post.getMember();
        return new MarketListingSummaryResponse(
                post.getPublicId(),
                post.getTitle(),
                new MarketListingSummaryResponse.Category(
                        listing.getCategory().getCode(), listing.getCategory().getName()),
                listing.getProductCondition(),
                listing.getTransactionMethod(),
                listing.getTradeStatus(),
                listing.getPrice(),
                listing.isNegotiable(),
                listing.isFree(),
                thumbnailImageUrl,
                sellerOf(seller),
                post.getViewCount(),
                post.getCommentCount(),
                listing.getCreatedAt(),
                listing.getUpdatedAt());
    }

    private static MarketListingSummaryResponse.Seller sellerOf(Member seller) {
        if (seller.isWithdrawn()) {
            return new MarketListingSummaryResponse.Seller(null, Member.WITHDRAWN_NICKNAME, null);
        }
        return new MarketListingSummaryResponse.Seller(
                seller.getPublicId(), seller.getNickname(), seller.getProfileImageUrl());
    }

    private MarketListingDetailResponse toDetail(
            MarketListing listing,
            List<String> images,
            int viewCount,
            boolean canEdit,
            boolean canDelete,
            boolean includeContact) {
        Post post = listing.getPost();
        Member seller = post.getMember();
        return new MarketListingDetailResponse(
                post.getPublicId(),
                post.getTitle(),
                post.getContent(),
                new MarketListingSummaryResponse.Category(
                        listing.getCategory().getCode(), listing.getCategory().getName()),
                listing.getProductCondition(),
                listing.getTransactionMethod(),
                listing.getTradeStatus(),
                listing.getPrice(),
                listing.isNegotiable(),
                listing.isFree(),
                includeContact && !seller.isWithdrawn() ? listing.getContact() : null,
                sellerOf(seller),
                images,
                coverImageUrl(post, images),
                viewCount,
                post.getCommentCount(),
                listing.getVersion(),
                canEdit,
                canDelete,
                post.getStatus(),
                listing.getCreatedAt(),
                listing.getUpdatedAt());
    }

    private Map<Long, String> findThumbnailUrls(List<MarketListing> listings) {
        if (listings.isEmpty()) {
            return Map.of();
        }
        List<Long> postIds = listings.stream().map(item -> item.getPost().getId()).toList();
        Map<Long, String> thumbnails = new LinkedHashMap<>();
        Map<String, String> ready =
                marketThumbnails.readyUrls(
                        listings.stream().map(item -> item.getPost().getPublicId()).toList());
        for (PostImage image : postImageRepository.findAllByPostIdsOrderBySortOrder(postIds)) {
            thumbnails.putIfAbsent(
                    image.getPost().getId(),
                    ready.getOrDefault(
                            image.getPost().getPublicId(), toListImageUrl(image.getImageUrl())));
        }
        // 사진 칸 사진이 없으면 본문의 첫 사진이 대표 사진이다.
        for (MarketListing listing : listings) {
            Post post = listing.getPost();
            if (thumbnails.containsKey(post.getId())) continue;
            String key = imageLifecycle.firstContentKey(post.getContent());
            if (key != null) {
                thumbnails.put(
                        post.getId(), ready.getOrDefault(post.getPublicId(), toListImageUrl(key)));
            } else if (ready.containsKey(post.getPublicId())) {
                // 본문에 base64 사진만 있으면 만들어 둔 썸네일이 유일한 대표 사진이다.
                thumbnails.put(post.getId(), ready.get(post.getPublicId()));
            }
        }
        return thumbnails;
    }

    private String toListImageUrl(String imageKey) {
        return imageKey.startsWith("public/posts/originals/m-")
                ? imageUrlResolver.toPublicUrl(imageKey)
                : imageUrlResolver.toThumbnailPublicUrl(imageKey);
    }

    /** 대표 사진을 따로 고르는 화면이 없어서 사진 칸의 첫 사진, 없으면 본문의 첫 S3 사진, 없으면 본문의 첫 base64 사진을 쓴다. */
    private String representativeImage(List<PostImage> images, String content) {
        if (!images.isEmpty()) return images.get(0).getImageUrl();
        String key = imageLifecycle.firstContentKey(content);
        return key != null ? key : marketThumbnails.inlineSource(content);
    }

    /** 사진 칸이 비었을 때 상세 사진 자리에 보여 줄 본문 사진. 수정 화면이 쓰는 images와 섞이지 않도록 따로 내린다. */
    private String coverImageUrl(Post post, List<String> images) {
        if (!images.isEmpty()) return null;
        String key = imageLifecycle.firstContentKey(post.getContent());
        return key != null
                ? imageUrlResolver.toPublicUrl(key)
                : marketThumbnails.readyUrls(List.of(post.getPublicId())).get(post.getPublicId());
    }

    private List<PostImage> toPostImages(List<String> imageUrls) {
        if (imageUrls.size() > MAX_IMAGES) {
            throw new CustomException(ErrorCode.MARKET_IMAGE_LIMIT_EXCEEDED);
        }
        List<String> storageValues =
                imageUrls.stream().map(imageUrlResolver::toStorageValue).toList();
        if (storageValues.stream().anyMatch(value -> !isAllowedOriginalImage(value))
                || storageValues.stream().distinct().count() != storageValues.size()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        List<PostImage> images = new ArrayList<>();
        int sortOrder = FIRST_IMAGE_SORT_ORDER;
        for (String storageValue : storageValues) {
            images.add(PostImage.builder().imageUrl(storageValue).sortOrder(sortOrder++).build());
        }
        return images;
    }

    private boolean isAllowedOriginalImage(String value) {
        return StringUtils.hasText(value)
                && value.startsWith(ORIGINAL_IMAGE_PREFIX)
                && !value.contains("..")
                && !value.contains("\\");
    }

    private MarketListing findVisible(String publicId) {
        MarketListing listing =
                marketListingRepository
                        .findDetailByPostPublicId(publicId)
                        .orElseThrow(() -> new CustomException(ErrorCode.MARKET_LISTING_NOT_FOUND));
        validateVisible(listing);
        return listing;
    }

    /** 숨김, 차단, 임시조치 판매글은 관리자 로그인 세션에만 보인다. 봇 위임과 API 토큰은 관리자여도 막는다. */
    private MarketListing findDetailVisibleTo(String publicId, CustomUserDetails userDetails) {
        MarketListing listing =
                marketListingRepository
                        .findDetailByPostPublicId(publicId)
                        .orElseThrow(() -> new CustomException(ErrorCode.MARKET_LISTING_NOT_FOUND));
        Post post = listing.getPost();
        boolean sessionAdmin =
                InquiryAccess.isSessionUser(userDetails) && InquiryAccess.isAdmin(userDetails);
        if (!post.isDeleted() && post.getStatus() != PostStatus.NORMAL && sessionAdmin) {
            return listing;
        }
        validateVisible(listing);
        return listing;
    }

    private MarketListing findForUpdate(String publicId) {
        MarketListing listing =
                marketListingRepository
                        .findForUpdateByPostPublicId(publicId)
                        .orElseThrow(() -> new CustomException(ErrorCode.MARKET_LISTING_NOT_FOUND));
        validateVisible(listing);
        return listing;
    }

    private void validateVisible(MarketListing listing) {
        Post post = listing.getPost();
        if (!post.isDeleted() && post.getStatus() == PostStatus.TEMPORARY_HOLD) {
            throw new CustomException(ErrorCode.CONTENT_TEMPORARILY_HELD);
        }
        if (post.isDeleted() || post.getStatus() != PostStatus.NORMAL) {
            throw new CustomException(ErrorCode.MARKET_LISTING_NOT_FOUND);
        }
    }

    private MarketCategory requireActiveCategory(String code) {
        MarketCategory category =
                marketCategoryRepository
                        .findByCode(code)
                        .orElseThrow(
                                () -> new CustomException(ErrorCode.MARKET_CATEGORY_NOT_FOUND));
        if (!category.isActive()) {
            throw new CustomException(ErrorCode.MARKET_CATEGORY_INACTIVE);
        }
        return category;
    }

    private Member requireMember(CustomUserDetails userDetails) {
        if (userDetails == null) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        return memberRepository
                .findByPublicId(userDetails.getPublicId())
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private void validateWriter(Post post, CustomUserDetails userDetails) {
        requireMember(userDetails);
        if (!isWriter(post, userDetails)) {
            throw new CustomException(ErrorCode.ACCESS_DENIED);
        }
    }

    private void validateVersion(MarketListing listing, long requestedVersion) {
        if (listing.getVersion() != requestedVersion) {
            throw new CustomException(ErrorCode.MARKET_LISTING_UPDATE_CONFLICT);
        }
    }

    private boolean isWriter(Post post, CustomUserDetails userDetails) {
        return userDetails != null
                && post.getMember() != null
                && post.getMember().getPublicId().equals(userDetails.getPublicId());
    }

    private boolean isAdmin(CustomUserDetails userDetails) {
        return userDetails != null
                && userDetails.getAuthorities().stream()
                        .anyMatch(
                                authority ->
                                        authority.getAuthority().equals(Role.ROLE_ADMIN.getKey()));
    }

    private void validatePage(int page, int size) {
        if (page < 1 || page > MAX_PAGE) {
            throw new CustomException(ErrorCode.MARKET_PAGE_LIMIT_EXCEEDED);
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new CustomException(ErrorCode.MARKET_INVALID_PAGE_SIZE);
        }
    }

    private String resolveWriterIp(String clientIp) {
        return StringUtils.hasText(clientIp) ? clientIp : DEFAULT_WRITER_IP;
    }
}
