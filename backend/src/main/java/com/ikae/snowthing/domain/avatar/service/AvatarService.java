package com.ikae.snowthing.domain.avatar.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.domain.avatar.catalog.AvatarCatalog;
import com.ikae.snowthing.domain.avatar.catalog.AvatarComposer;
import com.ikae.snowthing.domain.avatar.catalog.AvatarItem;
import com.ikae.snowthing.domain.avatar.catalog.AvatarOutfit;
import com.ikae.snowthing.domain.avatar.catalog.AvatarSlot;
import com.ikae.snowthing.domain.avatar.dto.AvatarCardResponse;
import com.ikae.snowthing.domain.avatar.dto.AvatarSaveResponse;
import com.ikae.snowthing.domain.avatar.dto.AvatarWardrobeResponse;
import com.ikae.snowthing.domain.avatar.entity.MemberAvatar;
import com.ikae.snowthing.domain.avatar.entity.MemberAvatarItem;
import com.ikae.snowthing.domain.avatar.repository.MemberAvatarItemRepository;
import com.ikae.snowthing.domain.avatar.repository.MemberAvatarRepository;
import com.ikae.snowthing.domain.image.service.ImageProcessingGate;
import com.ikae.snowthing.domain.image.service.ImageService;
import com.ikae.snowthing.domain.image.service.ProfileImageLifecycleService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.service.EmailNormalizer;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

@Service
public class AvatarService {
    private final AvatarCatalog catalog;
    private final AvatarComposer composer;
    private final AvatarUnlockService unlocks;
    private final MemberAvatarRepository avatars;
    private final MemberAvatarItemRepository avatarItems;
    private final MemberRepository members;
    private final EmailNormalizer normalizer;
    private final ImageService images;
    private final ProfileImageLifecycleService profileImages;
    private final ImageProcessingGate gate;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public AvatarService(
            AvatarCatalog catalog,
            AvatarComposer composer,
            AvatarUnlockService unlocks,
            MemberAvatarRepository avatars,
            MemberAvatarItemRepository avatarItems,
            MemberRepository members,
            EmailNormalizer normalizer,
            ImageService images,
            ProfileImageLifecycleService profileImages,
            ImageProcessingGate gate,
            Clock clock,
            PlatformTransactionManager manager) {
        this.catalog = catalog;
        this.composer = composer;
        this.unlocks = unlocks;
        this.avatars = avatars;
        this.avatarItems = avatarItems;
        this.members = members;
        this.normalizer = normalizer;
        this.images = images;
        this.profileImages = profileImages;
        this.gate = gate;
        this.clock = clock;
        this.transactions = new TransactionTemplate(manager);
    }

    /** 옷장을 열 때 해금 판단과 새 아이템 표시 기준 갱신을 함께 한다. 둘 다 몇 번을 호출해도 결과가 같다. */
    @Transactional
    public AvatarWardrobeResponse wardrobe(String email) {
        Member member = member(email);
        var progress = unlocks.grant(member.getId());
        List<MemberAvatarItem> owned = avatarItems.findByMemberId(member.getId());
        MemberAvatar avatar = avatars.findById(member.getId()).orElse(null);
        LocalDateTime seen = avatar == null ? null : avatar.getWardrobeSeenAt();
        List<String> newCodes =
                owned.stream()
                        .filter(item -> seen == null || item.getAcquiredAt().isAfter(seen))
                        .map(MemberAvatarItem::getItemCode)
                        .toList();
        if (avatar != null) avatar.markWardrobeSeen(LocalDateTime.now(clock));

        String iconUrl = avatar == null ? null : images.avatarUrl(avatar.getIconImageKey());
        return new AvatarWardrobeResponse(
                catalog.version(),
                avatar != null,
                iconUrl != null && iconUrl.equals(member.getProfileImageUrl()),
                iconUrl,
                avatar == null ? null : images.avatarUrl(avatar.getFullImageKey()),
                avatar == null ? catalog.defaultOutfit().codes() : catalog.current(avatar.codes()),
                owned.stream().map(MemberAvatarItem::getItemCode).toList(),
                newCodes,
                progress);
    }

    /** 검증 → 합성과 업로드(트랜잭션 밖) → 회원 행을 잠그고 착용 상태와 프로필 아이콘 교체. 같은 조합 파일은 다시 만들지 않는다. */
    public AvatarSaveResponse save(String email, Map<AvatarSlot, String> requested) {
        Member member = member(email);
        AvatarOutfit outfit = catalog.validate(requested);
        Set<String> owned =
                avatarItems.findByMemberId(member.getId()).stream()
                        .map(MemberAvatarItem::getItemCode)
                        .collect(Collectors.toSet());
        for (String code : outfit.codes().values()) {
            AvatarItem item = catalog.item(code);
            if (!item.free() && !owned.contains(code))
                throw new CustomException(ErrorCode.AVATAR_ITEM_LOCKED);
        }

        String iconKey = ImageService.avatarKey('i', composer.iconHash(outfit));
        String fullKey = ImageService.avatarKey('f', composer.fullHash(outfit));
        ensureUploaded(outfit, iconKey, fullKey);

        transactions.executeWithoutResult(
                status -> {
                    Member locked =
                            members.findByEmailForUpdate(normalizer.normalize(email))
                                    .orElseThrow(
                                            () -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
                    MemberAvatar avatar =
                            avatars.findById(locked.getId())
                                    .orElseGet(() -> new MemberAvatar(locked.getId()));
                    String previousIcon = avatar.getIconImageKey();
                    String previousFull = avatar.getFullImageKey();
                    avatar.wear(outfit, iconKey, fullKey);
                    avatars.save(avatar);
                    profileImages.cancelAvatarRelease(iconKey);
                    profileImages.cancelAvatarRelease(fullKey);
                    if (previousIcon != null && !previousIcon.equals(iconKey))
                        profileImages.queueAvatarRelease(previousIcon);
                    if (previousFull != null && !previousFull.equals(fullKey))
                        profileImages.queueAvatarRelease(previousFull);
                    profileImages.replaceProfileImage(locked, images.avatarUrl(iconKey));
                });

        // 다른 회원이 같은 조합을 벗은 직후 정리 작업이 파일을 지우는 경계를 줄이려고, 커밋 뒤 한 번 더 확인한다.
        ensureUploaded(outfit, iconKey, fullKey);
        return new AvatarSaveResponse(images.avatarUrl(iconKey), images.avatarUrl(fullKey));
    }

    /** 사진을 쓰던 회원이 저장해 둔 아바타로 프로필 아이콘을 되돌린다. */
    public AvatarSaveResponse useAsProfile(String email) {
        return transactions.execute(
                status -> {
                    Member locked =
                            members.findByEmailForUpdate(normalizer.normalize(email))
                                    .orElseThrow(
                                            () -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
                    MemberAvatar avatar =
                            avatars.findById(locked.getId())
                                    .orElseThrow(
                                            () -> new CustomException(ErrorCode.AVATAR_NOT_FOUND));
                    String iconUrl = images.avatarUrl(avatar.getIconImageKey());
                    profileImages.replaceProfileImage(locked, iconUrl);
                    return new AvatarSaveResponse(
                            iconUrl, images.avatarUrl(avatar.getFullImageKey()));
                });
    }

    @Transactional(readOnly = true)
    public AvatarCardResponse card(String publicId) {
        Member member =
                members.findByPublicId(publicId)
                        .filter(found -> found.getStatus() != MemberStatus.WITHDRAWN)
                        .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
        String fullUrl =
                avatars.findById(member.getId())
                        .map(avatar -> images.avatarUrl(avatar.getFullImageKey()))
                        .orElse(null);
        return new AvatarCardResponse(
                member.getPublicId(), member.getNickname(), member.getProfileImageUrl(), fullUrl);
    }

    private void ensureUploaded(AvatarOutfit outfit, String iconKey, String fullKey) {
        boolean iconExists = images.avatarExists(iconKey);
        boolean fullExists = images.avatarExists(fullKey);
        if (iconExists && fullExists) return;
        AvatarComposer.Composed composed = gate.run(() -> composer.compose(outfit));
        if (!iconExists) images.putAvatar(iconKey, composed.icon());
        if (!fullExists) images.putAvatar(fullKey, composed.full());
    }

    private Member member(String email) {
        return members.findByEmail(normalizer.normalize(email))
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
    }
}
