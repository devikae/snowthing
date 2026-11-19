package com.ikae.snowthing.domain.avatar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ikae.snowthing.domain.avatar.catalog.AvatarCatalog;
import com.ikae.snowthing.domain.avatar.catalog.AvatarSlot;
import com.ikae.snowthing.domain.avatar.entity.MemberAvatar;
import com.ikae.snowthing.domain.avatar.repository.MemberAvatarItemRepository;
import com.ikae.snowthing.domain.avatar.repository.MemberAvatarRepository;
import com.ikae.snowthing.domain.avatar.service.AvatarService;
import com.ikae.snowthing.domain.avatar.service.AvatarUnlockService;
import com.ikae.snowthing.domain.image.entity.ProfileImageCleanup;
import com.ikae.snowthing.domain.image.repository.ProfileImageCleanupRepository;
import com.ikae.snowthing.domain.image.service.ImageService;
import com.ikae.snowthing.domain.image.service.ProfileImageLifecycleService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.post.entity.Post;
import com.ikae.snowthing.domain.post.entity.PostCategory;
import com.ikae.snowthing.domain.post.repository.PostCategoryRepository;
import com.ikae.snowthing.domain.post.repository.PostRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

@SpringBootTest
class AvatarIntegrationTest {
    private static final String PREFIX = "https://images.snowthing.org/";
    private static final String PHOTO_KEY =
            "public/profiles/22222222-2222-2222-2222-222222222222.jpg";

    @Autowired AvatarService avatarService;
    @Autowired AvatarUnlockService unlocks;
    @Autowired AvatarCatalog catalog;
    @Autowired MemberAvatarRepository avatars;
    @Autowired MemberAvatarItemRepository avatarItems;
    @Autowired ProfileImageLifecycleService lifecycle;
    @Autowired ProfileImageCleanupRepository jobs;
    @Autowired MemberRepository members;
    @Autowired PostRepository posts;
    @Autowired PostCategoryRepository categories;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ImageService images;

    private final String email = "avatar-it@example.test";
    private Member member;
    private final Set<String> uploaded = ConcurrentHashMap.newKeySet();

    @BeforeEach
    void setup() {
        member =
                members.saveAndFlush(
                        Member.builder()
                                .email(email)
                                .nickname("아바타테스트")
                                .profileImageUrl(PREFIX + PHOTO_KEY)
                                .build());
        when(images.isAvatarKey(any()))
                .thenAnswer(
                        i -> {
                            String key = i.getArgument(0);
                            return key != null && key.startsWith("public/avatars/");
                        });
        when(images.avatarUrl(anyString())).thenAnswer(i -> PREFIX + i.getArgument(0));
        when(images.avatarKeyOf(any()))
                .thenAnswer(
                        i -> {
                            String url = i.getArgument(0);
                            return url != null && url.startsWith(PREFIX + "public/avatars/")
                                    ? Optional.of(url.substring(PREFIX.length()))
                                    : Optional.empty();
                        });
        // S3 대신 올린 키를 기억해서 "이미 있으면 다시 만들지 않는다"를 확인한다.
        doAnswer(i -> uploaded.add(i.getArgument(0))).when(images).putAvatar(anyString(), any());
        when(images.avatarExists(anyString())).thenAnswer(i -> uploaded.contains(i.getArgument(0)));
        when(images.profileKey(any()))
                .thenAnswer(
                        i -> {
                            String url = i.getArgument(0);
                            return url != null && url.startsWith(PREFIX + "public/profiles/")
                                    ? Optional.of(url.substring(PREFIX.length()))
                                    : Optional.empty();
                        });
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM member_avatar_item WHERE member_id = ?", member.getId());
        jdbc.update("DELETE FROM member_avatar WHERE member_id = ?", member.getId());
        jdbc.update("DELETE FROM post WHERE member_id = ?", member.getId());
        jobs.deleteAll();
        members.deleteById(member.getId());
    }

    private Map<AvatarSlot, String> defaults() {
        return new EnumMap<>(catalog.defaultOutfit().codes());
    }

    @Test
    void firstSaveUploadsBothImagesSwapsProfileIconAndQueuesOldPhoto() {
        var saved = avatarService.save(email, defaults());

        verify(images, times(2)).putAvatar(anyString(), any());
        assertThat(saved.iconUrl()).startsWith(PREFIX + "public/avatars/i-");
        assertThat(saved.fullUrl()).startsWith(PREFIX + "public/avatars/f-");
        assertThat(members.findByEmail(email).orElseThrow().getProfileImageUrl())
                .isEqualTo(saved.iconUrl());
        assertThat(jobs.findById(PHOTO_KEY)).isPresent();
        assertThat(avatarService.wardrobe(email).usingAvatar()).isTrue();
    }

    @Test
    void sameOutfitReusesExistingFilesWithoutComposing() {
        avatarService.save(email, defaults());
        avatarService.save(email, defaults());
        // 첫 저장에서 아이콘과 전신 두 장만 올리고, 두 번째 저장은 아무것도 올리지 않는다.
        verify(images, times(2)).putAvatar(anyString(), any());
    }

    @Test
    void lockedItemIsRejectedUntilUnlocked() {
        Map<AvatarSlot, String> codes = defaults();
        codes.put(AvatarSlot.JACKET, "jacket/volcom-orange");
        assertThatThrownBy(() -> avatarService.save(email, codes))
                .isInstanceOf(CustomException.class)
                .extracting(e -> ((CustomException) e).getErrorCode())
                .isEqualTo(ErrorCode.AVATAR_ITEM_LOCKED);

        jdbc.update(
                "INSERT INTO member_avatar_item (member_id, item_code, acquired_at, source)"
                        + " VALUES (?, 'jacket/volcom-orange', NOW(6), 'CARPOOL_POSTED')",
                member.getId());
        assertThat(avatarService.save(email, codes).iconUrl()).isNotBlank();
    }

    @Test
    void unlockIsGrantedOnceEvenWhenWardrobeOpensConcurrently() throws Exception {
        PostCategory category =
                categories
                        .findByCode("FREE")
                        .orElseGet(
                                () ->
                                        categories.save(
                                                PostCategory.builder()
                                                        .name("자유게시판")
                                                        .code("FREE")
                                                        .build()));
        posts.saveAndFlush(
                Post.builder()
                        .member(member)
                        .category(category)
                        .title("첫 글")
                        .content("내용")
                        .writerIp("127.0.0.1")
                        .isAnonymous(false)
                        .build());

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        try {
            CompletableFuture<?>[] calls = new CompletableFuture<?>[4];
            for (int i = 0; i < calls.length; i++) {
                calls[i] =
                        CompletableFuture.runAsync(
                                () -> {
                                    try {
                                        start.await();
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                    }
                                    unlocks.grant(member.getId());
                                },
                                pool);
            }
            start.countDown();
            CompletableFuture.allOf(calls).get();
        } finally {
            pool.shutdown();
        }

        assertThat(avatarItems.findByMemberId(member.getId()))
                .extracting(item -> item.getItemCode())
                .containsExactly("beanie/goggles-beanie");
        var wardrobe = avatarService.wardrobe(email);
        assertThat(wardrobe.newCodes()).containsExactly("beanie/goggles-beanie");
    }

    @Test
    void cleanupKeepsAvatarFileWornByAnyMemberAndSkipsCdnInvalidation() {
        String worn = "public/avatars/i-" + "a".repeat(32) + ".png";
        String released = "public/avatars/f-" + "b".repeat(32) + ".png";
        MemberAvatar avatar = new MemberAvatar(member.getId());
        avatar.wear(catalog.defaultOutfit(), worn, "public/avatars/f-" + "c".repeat(32) + ".png");
        avatars.saveAndFlush(avatar);
        Instant past = Instant.now().minusSeconds(1);
        jobs.saveAndFlush(new ProfileImageCleanup(worn, PREFIX + worn, past));
        jobs.saveAndFlush(new ProfileImageCleanup(released, PREFIX + released, past));

        lifecycle.cleanOne(worn);
        lifecycle.cleanOne(released);

        verify(images, never()).deleteAvatarImage(worn);
        verify(images).deleteAvatarImage(released);
        verify(images, never()).deleteProfileImage(any());
        assertThat(jobs.findById(worn)).isEmpty();
        assertThat(jobs.findById(released)).isEmpty();
    }

    @Test
    void cardHidesWithdrawnMembersAndShowsFullImageWhenSaved() {
        assertThat(avatarService.card(member.getPublicId()).fullImageUrl()).isNull();
        var saved = avatarService.save(email, defaults());
        var card = avatarService.card(member.getPublicId());
        assertThat(card.fullImageUrl()).isEqualTo(saved.fullUrl());
        assertThat(card.nickname()).isEqualTo("아바타테스트");

        Member withdrawn =
                members.saveAndFlush(
                        Member.builder()
                                .email("avatar-withdrawn@example.test")
                                .nickname("탈퇴회원")
                                .status(MemberStatus.WITHDRAWN)
                                .build());
        try {
            assertThatThrownBy(() -> avatarService.card(withdrawn.getPublicId()))
                    .isInstanceOf(CustomException.class)
                    .extracting(e -> ((CustomException) e).getErrorCode())
                    .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        } finally {
            members.deleteById(withdrawn.getId());
        }
    }
}
