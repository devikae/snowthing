package com.ikae.snowthing.domain.member.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.member.dto.MemberPasswordChangeRequest;
import com.ikae.snowthing.domain.member.dto.MemberProfileUpdateRequest;
import com.ikae.snowthing.domain.member.dto.MemberSettingsResponse;
import com.ikae.snowthing.domain.member.dto.MemberSignUpRequest;
import com.ikae.snowthing.domain.member.dto.MemberSignUpResponse;
import com.ikae.snowthing.domain.member.entity.*;
import com.ikae.snowthing.domain.member.event.MemberSignedUpEvent;
import com.ikae.snowthing.domain.member.repository.*;
import com.ikae.snowthing.domain.member.validation.NicknamePolicy;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomAuthException;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.token.MemberAuthRevoker;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberService {

    private final MemberRepository memberRepository;
    private final ResortRepository resortRepository;
    private final RidingStyleRepository ridingStyleRepository;
    private final MemberResortRepository memberResortRepository;
    private final MemberRidingStyleRepository memberRidingStyleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailNormalizer emailNormalizer;
    private final ApplicationEventPublisher eventPublisher;
    private final WithdrawnEmailService withdrawnEmails;
    private final MemberAuthRevoker memberAuthRevoker;

    private Member requireMember(String email) {
        return memberRepository
                .findByEmail(emailNormalizer.normalize(email))
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private Member requireMemberForUpdate(String email) {
        return memberRepository
                .findByEmailForUpdate(emailNormalizer.normalize(email))
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
    }

    public MemberSettingsResponse getMySettings(String email) {
        Member member = requireMember(email);
        return new MemberSettingsResponse(
                member.getPublicId(),
                member.getEmail(),
                member.getNickname(),
                member.getProfileImageUrl(),
                member.getBio(),
                member.getDepartureRegion(),
                member.getPassword() != null,
                memberResortRepository.findAllByMemberIdWithResort(member.getId()).stream()
                        .map(
                                item ->
                                        new MemberSettingsResponse.Preference(
                                                item.getResort().getId(),
                                                item.getResort().getName()))
                        .toList(),
                memberRidingStyleRepository
                        .findAllByMemberIdWithRidingStyle(member.getId())
                        .stream()
                        .map(
                                item ->
                                        new MemberSettingsResponse.Preference(
                                                item.getRidingStyle().getId(),
                                                item.getRidingStyle().getStyleName()))
                        .toList());
    }

    public boolean isNicknameAvailable(String email, String nickname) {
        Member member = requireMember(email);
        return member.getNickname().equals(nickname)
                || (!NicknamePolicy.isReserved(nickname)
                        && !memberRepository.existsByNickname(nickname));
    }

    @Transactional
    public String changePassword(String email, MemberPasswordChangeRequest request) {
        Member member = requireMemberForUpdate(email);
        if (member.getPassword() == null) {
            throw new CustomException(ErrorCode.PASSWORD_CHANGE_UNAVAILABLE);
        }
        if (!passwordEncoder.matches(request.currentPassword(), member.getPassword())) {
            throw new CustomException(ErrorCode.CURRENT_PASSWORD_MISMATCH);
        }
        member.changePassword(passwordEncoder.encode(request.newPassword()));
        // IKA-136 다른 기기의 리프레시 토큰을 지운다. Redis가 실패하면 503으로 이 트랜잭션도 되돌린다.
        memberAuthRevoker.revokeAllOrThrow(member.getPublicId());
        return member.getPublicId();
    }

    @Transactional
    public void setMyProfileImage(String email, String imageUrl) {
        Member member = requireMemberForUpdate(email);
        member.updateProfile(
                member.getNickname(), member.getBio(), member.getDepartureRegion(), imageUrl);
    }

    @Transactional
    public MemberSignUpResponse signUp(MemberSignUpRequest request) {
        String normalizedEmail = emailNormalizer.normalize(request.getEmail());
        if (memberRepository.existsByEmail(normalizedEmail)) {
            throw new CustomException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        withdrawnEmails.requireNotBlocked(normalizedEmail);
        if (NicknamePolicy.isReserved(request.getNickname())) {
            throw new CustomAuthException(ErrorCode.RESERVED_NICKNAME);
        }
        if (memberRepository.existsByNickname(request.getNickname())) {
            throw new CustomAuthException(ErrorCode.DUPLICATE_NICKNAME);
        }

        String encodedPassword = passwordEncoder.encode(request.getPassword());
        Member member = request.toEntity(encodedPassword, normalizedEmail);

        Member savedMember;
        try {
            savedMember = memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException exception) {
            // 사전 검사를 같이 통과한 동시 가입은 여기서 진다. 걸린 제약에 맞는 오류로 바꾼다.
            MemberUniqueConstraint violated =
                    violatedConstraint(exception).orElseThrow(() -> exception);
            if (violated == MemberUniqueConstraint.EMAIL) {
                throw new CustomException(ErrorCode.EMAIL_ALREADY_REGISTERED, exception);
            }
            throw new CustomAuthException(ErrorCode.DUPLICATE_NICKNAME);
        }

        if (!request.getResortIds().isEmpty()) {
            // 해외 리조트나 비활성 리조트는 고를 수 없다. 가입 흐름은 기존처럼 없는 ID를 조용히 건너뛴다.
            List<Resort> resorts =
                    resortRepository.findAllById(request.getResortIds()).stream()
                            .filter(Resort::isServiceTarget)
                            .toList();
            List<MemberResort> memberResorts =
                    resorts.stream()
                            .map(
                                    resort ->
                                            MemberResort.builder()
                                                    .member(savedMember)
                                                    .resort(resort)
                                                    .build())
                            .toList();
            memberResortRepository.saveAll(memberResorts);
        }

        if (!request.getRidingStyleIds().isEmpty()) {
            List<RidingStyle> ridingStyles =
                    ridingStyleRepository.findAllById(request.getRidingStyleIds());
            List<MemberRidingStyle> memberRidingStyles =
                    ridingStyles.stream()
                            .map(
                                    style ->
                                            MemberRidingStyle.builder()
                                                    .member(savedMember)
                                                    .ridingStyle(style)
                                                    .build())
                            .toList();
            memberRidingStyleRepository.saveAll(memberRidingStyles);
        }

        eventPublisher.publishEvent(
                new MemberSignedUpEvent(savedMember.getNickname(), "EMAIL", null));
        return MemberSignUpResponse.from(savedMember);
    }

    @Transactional
    public MemberSignUpResponse updateMyProfile(String email, MemberProfileUpdateRequest request) {
        Member member = requireMemberForUpdate(email);

        // 이미 쓰던 닉네임은 그대로 저장할 수 있고, 새로 바꿀 때만 막는다.
        if (!member.getNickname().equals(request.getNickname())
                && NicknamePolicy.isReserved(request.getNickname())) {
            throw new CustomAuthException(ErrorCode.RESERVED_NICKNAME);
        }

        // 닉네임 변경 시 기존 닉네임과 다르고 타 유저와 중복되는지 사전 검사
        if (!member.getNickname().equals(request.getNickname())
                && memberRepository.existsByNickname(request.getNickname())) {
            throw new CustomAuthException(ErrorCode.DUPLICATE_NICKNAME);
        }

        Set<Long> resortIds = new LinkedHashSet<>(request.getResortIds());
        Set<Long> styleIds = new LinkedHashSet<>(request.getRidingStyleIds());
        // 해외 리조트나 비활성 리조트가 섞이면 개수가 맞지 않아 INVALID_INPUT이 된다.
        List<Resort> resorts =
                resortRepository.findAllById(resortIds).stream()
                        .filter(Resort::isServiceTarget)
                        .toList();
        List<RidingStyle> ridingStyles = ridingStyleRepository.findAllById(styleIds);
        if (resorts.size() != resortIds.size() || ridingStyles.size() != styleIds.size()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }

        // 1. 기본 프로필 정보 업데이트 (Dirty Checking)
        member.updateProfile(
                request.getNickname(),
                request.getBio(),
                request.getDepartureRegion(),
                member.getProfileImageUrl());

        try {
            memberRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            if (violatedConstraint(exception)
                    .filter(MemberUniqueConstraint.NICKNAME::equals)
                    .isPresent()) {
                throw new CustomException(ErrorCode.DUPLICATE_NICKNAME, exception);
            }
            throw exception;
        }

        // 2. 기존 N:M 선호 스키장 삭제 후 재등록
        memberResortRepository.deleteAllByMemberId(member.getId());
        if (!request.getResortIds().isEmpty()) {
            List<MemberResort> newMemberResorts =
                    resorts.stream()
                            .map(
                                    resort ->
                                            MemberResort.builder()
                                                    .member(member)
                                                    .resort(resort)
                                                    .build())
                            .toList();
            memberResortRepository.saveAll(newMemberResorts);
        }

        // 3. 기존 N:M 라이딩 성향 삭제 후 재등록
        memberRidingStyleRepository.deleteAllByMemberId(member.getId());
        if (!request.getRidingStyleIds().isEmpty()) {
            List<MemberRidingStyle> newMemberRidingStyles =
                    ridingStyles.stream()
                            .map(
                                    style ->
                                            MemberRidingStyle.builder()
                                                    .member(member)
                                                    .ridingStyle(style)
                                                    .build())
                            .toList();
            memberRidingStyleRepository.saveAll(newMemberRidingStyles);
        }

        return MemberSignUpResponse.from(member);
    }

    /** 원인 사슬에서 회원 unique 제약(이메일, 닉네임) 위반을 찾는다. 다른 제약이면 비어 있다. */
    private static Optional<MemberUniqueConstraint> violatedConstraint(
            DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return MemberUniqueConstraint.fromDatabaseName(violation.getConstraintName());
            }
        }
        return Optional.empty();
    }
}
