package com.ikae.snowthing.domain.image.service;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.ikae.snowthing.domain.avatar.repository.MemberAvatarRepository;
import com.ikae.snowthing.domain.image.dto.ImageUploadResponse;
import com.ikae.snowthing.domain.image.entity.ProfileImageCleanup;
import com.ikae.snowthing.domain.image.repository.ProfileImageCleanupRepository;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.service.EmailNormalizer;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class ProfileImageLifecycleService {
    private final ImageService images;
    private final MemberRepository members;
    private final ProfileImageCleanupRepository jobs;
    private final EmailNormalizer normalizer;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final MemberAvatarRepository avatars;

    public ProfileImageLifecycleService(
            ImageService images,
            MemberRepository members,
            ProfileImageCleanupRepository jobs,
            EmailNormalizer normalizer,
            Clock clock,
            PlatformTransactionManager manager,
            MemberAvatarRepository avatars) {
        this.images = images;
        this.members = members;
        this.jobs = jobs;
        this.normalizer = normalizer;
        this.clock = clock;
        this.avatars = avatars;
        transactions = new TransactionTemplate(manager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ImageUploadResponse upload(String email, MultipartFile file) {
        String key = "public/profiles/" + UUID.randomUUID() + ".jpg";
        ImageService.PreparedProfileImage prepared = images.prepareProfileImage(file, key);
        return uploadPrepared(email, prepared);
    }

    public ImageUploadResponse uploadPrepared(
            String email, ImageService.PreparedProfileImage prepared) {
        String key = prepared.key();
        String url = images.profileUrl(key);
        // Commit recovery intent before touching S3, including for a process crash.
        transactions.executeWithoutResult(
                status ->
                        jobs.saveAndFlush(
                                new ProfileImageCleanup(
                                        key, url, clock.instant().plus(Duration.ofHours(24)))));
        try {
            ImageUploadResponse uploaded = images.uploadPreparedProfileImage(prepared);
            transactions.executeWithoutResult(
                    status -> {
                        Member member = member(email);
                        queuePrevious(member.getProfileImageUrl());
                        member.updateProfile(
                                member.getNickname(),
                                member.getBio(),
                                member.getDepartureRegion(),
                                uploaded.imageUrl());
                        jobs.deleteById(key); // Removal and account attachment commit atomically.
                    });
            return uploaded;
        } catch (RuntimeException exception) {
            try {
                transactions.executeWithoutResult(
                        status ->
                                jobs.findForUpdate(key)
                                        .ifPresent(job -> job.retryAt(clock.instant())));
                cleanOne(key);
            } catch (RuntimeException cleanupFailure) {
                exception.addSuppressed(cleanupFailure); // Durable job remains for retry.
            }
            throw exception;
        }
    }

    public void reset(String email) {
        transactions.executeWithoutResult(
                status -> {
                    Member member = member(email);
                    queuePrevious(member.getProfileImageUrl());
                    member.updateProfile(
                            member.getNickname(),
                            member.getBio(),
                            member.getDepartureRegion(),
                            null);
                });
    }

    /** 호출자 트랜잭션에 참여한다. 탈퇴가 커밋되어 회원이 사진을 참조하지 않게 된 뒤에 cleanup이 지운다. */
    public void queueForCleanup(String url) {
        queuePrevious(url);
    }

    private Member member(String email) {
        return members.findByEmailForUpdate(normalizer.normalize(email))
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private void queuePrevious(String url) {
        images.profileKey(url)
                .ifPresent(key -> jobs.save(new ProfileImageCleanup(key, url, clock.instant())));
        images.avatarKeyOf(url).ifPresent(this::queueAvatarRelease);
    }

    /**
     * 아바타 저장 트랜잭션 안에서 프로필 아이콘을 바꾼다. 호출자가 회원 행을 잠근 상태여야 한다. 이전 사진은 기존 규칙대로, 이전 아바타 아이콘은 하루 뒤 참조를 다시
     * 확인하고 정리한다.
     */
    public void replaceProfileImage(Member member, String url) {
        if (url.equals(member.getProfileImageUrl())) return;
        queuePrevious(member.getProfileImageUrl());
        member.updateProfile(
                member.getNickname(), member.getBio(), member.getDepartureRegion(), url);
    }

    /** 같은 조합 파일을 다른 회원이 곧 다시 입을 수 있어 하루 유예한다. 삭제 직전에 참조를 다시 확인한다. */
    public void queueAvatarRelease(String key) {
        jobs.save(
                new ProfileImageCleanup(
                        key, images.avatarUrl(key), clock.instant().plus(Duration.ofDays(1))));
    }

    /** 새로 입은 파일에 걸린 정리 예약을 지운다. */
    public void cancelAvatarRelease(String key) {
        jobs.findById(key).ifPresent(jobs::delete);
    }

    @Scheduled(fixedDelayString = "${snowthing.profile-images.cleanup-delay-ms:60000}")
    public void cleanup() {
        for (var job :
                jobs.findByNotBeforeLessThanEqualOrderByNotBeforeAsc(
                        clock.instant(), PageRequest.of(0, 50))) {
            try {
                cleanOne(job.getKey());
            } catch (RuntimeException exception) {
                log.warn(
                        "Profile image cleanup transaction failed: type={}",
                        exception.getClass().getSimpleName());
            }
        }
    }

    public void cleanOne(String key) {
        boolean readyForDeletion =
                Boolean.TRUE.equals(
                        transactions.execute(
                                status ->
                                        jobs.findForUpdate(key)
                                                .map(
                                                        job -> {
                                                            if (job.getNotBefore()
                                                                    .isAfter(clock.instant())) {
                                                                return false;
                                                            }
                                                            // Never delete a currently referenced
                                                            // object, even
                                                            // after recovery races.
                                                            if (members.existsByProfileImageUrl(
                                                                            job.getUrl())
                                                                    || (images.isAvatarKey(key)
                                                                            && avatars
                                                                                    .isImageKeyInUse(
                                                                                            key))) {
                                                                jobs.delete(job);
                                                                return false;
                                                            }
                                                            job.lease(
                                                                    clock.instant()
                                                                            .plus(
                                                                                    Duration
                                                                                            .ofMinutes(
                                                                                                    5)));
                                                            return true;
                                                        })
                                                .orElse(false)));

        if (!readyForDeletion) {
            return;
        }

        try {
            if (images.isAvatarKey(key)) images.deleteAvatarImage(key);
            else images.deleteProfileImage(key);
            transactions.executeWithoutResult(status -> jobs.deleteById(key));
        } catch (RuntimeException failure) {
            transactions.executeWithoutResult(
                    status ->
                            jobs.findForUpdate(key)
                                    .ifPresent(
                                            job -> {
                                                job.retryAt(
                                                        clock.instant()
                                                                .plus(
                                                                        Duration.ofMinutes(
                                                                                Math.min(
                                                                                        60,
                                                                                        1L
                                                                                                << Math
                                                                                                        .min(
                                                                                                                job
                                                                                                                        .getAttempts(),
                                                                                                                6)))));
                                                log.warn(
                                                        "Profile image cleanup deferred: attempt={}, type={}",
                                                        job.getAttempts(),
                                                        failure.getClass().getSimpleName());
                                            }));
        }
    }
}
