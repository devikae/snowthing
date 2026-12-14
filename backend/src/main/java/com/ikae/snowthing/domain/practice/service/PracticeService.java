package com.ikae.snowthing.domain.practice.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.practice.dto.MyPracticeResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeProgressResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeShareTokenResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeSkillResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeStampRequest;
import com.ikae.snowthing.domain.practice.dto.PracticeStampResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeSummaryResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeTitle;
import com.ikae.snowthing.domain.practice.dto.PracticeTitleItem;
import com.ikae.snowthing.domain.practice.dto.SharedPracticeResponse;
import com.ikae.snowthing.domain.practice.entity.PracticeProfile;
import com.ikae.snowthing.domain.practice.entity.PracticeSkill;
import com.ikae.snowthing.domain.practice.entity.PracticeSport;
import com.ikae.snowthing.domain.practice.model.PracticeDays;
import com.ikae.snowthing.domain.practice.model.PracticeLevel;
import com.ikae.snowthing.domain.practice.repository.PracticeProfileRepository;
import com.ikae.snowthing.domain.practice.repository.PracticeSkillRepository;
import com.ikae.snowthing.domain.practice.repository.PracticeStampRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;

/** 연습 스티커북. 설계: docs/conception/040_practice_stickerbook/01_design.md */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PracticeService {

    /** 리조트에서 바로 못 누르고 집에서 누르는 경우를 받는다. 더 길게 열면 몰아서 채울 수 있다. */
    static final int RECORDABLE_DAYS_BACK = 3;

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PracticeSkillRepository skillRepository;
    private final PracticeStampRepository stampRepository;
    private final PracticeProfileRepository profileRepository;
    private final MemberRepository memberRepository;
    private final Clock clock;

    public List<PracticeSkillResponse> getOpenSkills() {
        return openSkills().stream().map(PracticeSkillResponse::from).toList();
    }

    public MyPracticeResponse getMine(Long memberId) {
        LocalDate today = today();
        LocalDate from = today.minusDays(RECORDABLE_DAYS_BACK);
        List<PracticeSkill> skills = openSkills();
        Map<Long, Long> days = daysBySkill(memberId);
        List<PracticeStampResponse> recent =
                stampRepository.findRecent(memberId, from).stream()
                        .filter(stamp -> stamp.getSkill().isOpen())
                        .map(
                                stamp ->
                                        new PracticeStampResponse(
                                                stamp.getSkill().getCode(), stamp.getPracticedOn()))
                        .toList();
        Optional<PracticeProfile> profile = profileRepository.findWithTitle(memberId);
        return new MyPracticeResponse(
                today,
                from,
                stampRepository.countPracticedDays(memberId),
                progress(skills, days),
                recent,
                profile.map(found -> titleCode(found, days)).orElse(null),
                profile.map(PracticeProfile::getShareToken).orElse(null));
    }

    /** 같은 날 도장이 이미 있으면 오류 없이 현재 상태를 돌려준다. */
    @Transactional
    public MyPracticeResponse stamp(Long memberId, PracticeStampRequest request) {
        requireRecordable(request.date());
        PracticeSkill skill = findSkill(request.skillCode());
        if (!skill.isOpen()) {
            throw new CustomException(ErrorCode.PRACTICE_SKILL_CLOSED);
        }
        stampRepository.insertIgnoringDuplicate(memberId, skill.getId(), request.date(), now());
        return getMine(memberId);
    }

    /** 잘못 누른 것만 고치게 최근 3일 안의 본인 도장만 지운다. 없으면 그대로 돌려준다. */
    @Transactional
    public MyPracticeResponse cancel(Long memberId, String skillCode, LocalDate date) {
        requireRecordable(date);
        PracticeSkill skill = findSkill(skillCode);
        stampRepository.deleteStamp(memberId, skill.getId(), date);
        return getMine(memberId);
    }

    /** skillCode가 null이면 칭호를 뗀다. 회원 행을 잠가 같은 회원의 동시 요청이 설정 줄을 두 번 만들지 않게 한다. */
    @Transactional
    public MyPracticeResponse chooseTitle(Long memberId, String skillCode) {
        PracticeProfile profile = lockProfile(memberId);
        if (skillCode == null || skillCode.isBlank()) {
            profile.chooseTitle(null);
        } else {
            PracticeSkill skill = findSkill(skillCode);
            if (!skill.isOpen() || stampRepository.countDays(memberId, skill.getId()) < 1) {
                throw new CustomException(ErrorCode.PRACTICE_TITLE_NOT_ALLOWED);
            }
            profile.chooseTitle(skill);
        }
        return getMine(memberId);
    }

    @Transactional
    public PracticeShareTokenResponse enableShare(Long memberId) {
        return new PracticeShareTokenResponse(lockProfile(memberId).enableShare());
    }

    @Transactional
    public void disableShare(Long memberId) {
        profileRepository.findById(memberId).ifPresent(PracticeProfile::disableShare);
    }

    public SharedPracticeResponse getShared(String shareToken) {
        if (!isUuid(shareToken)) {
            throw new CustomException(ErrorCode.PRACTICE_SHARE_NOT_FOUND);
        }
        PracticeProfile profile =
                profileRepository
                        .findByShareToken(shareToken)
                        .orElseThrow(() -> new CustomException(ErrorCode.PRACTICE_SHARE_NOT_FOUND));
        Member member = activeMember(profile.getMemberId());
        List<PracticeSkill> skills = openSkills();
        Map<Long, Long> days = daysBySkill(member.getId());
        String titleCode = titleCode(profile, days);
        List<PracticeTitleItem> titles =
                skills.stream()
                        .filter(skill -> days.getOrDefault(skill.getId(), 0L) > 0)
                        .map(
                                skill -> {
                                    long count = days.get(skill.getId());
                                    return new PracticeTitleItem(
                                            skill.getCode(),
                                            skill.getName(),
                                            count,
                                            PracticeLevel.of(count));
                                })
                        .sorted(
                                Comparator.comparing(
                                                (PracticeTitleItem item) ->
                                                        !item.code().equals(titleCode))
                                        .thenComparing(
                                                PracticeTitleItem::days, Comparator.reverseOrder()))
                        .toList();
        return new SharedPracticeResponse(
                member.getNickname(),
                member.getProfileImageUrl(),
                stampRepository.countPracticedDays(member.getId()),
                progress(skills, days),
                titles,
                titleCode);
    }

    /** 공유를 켠 활성 회원만 준다. 나머지는 모두 404라 공유 여부 말고는 알 수 없다. */
    public PracticeSummaryResponse getSummary(String memberPublicId) {
        Member member =
                memberRepository
                        .findByPublicId(memberPublicId)
                        .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                        .orElseThrow(() -> new CustomException(ErrorCode.PRACTICE_SHARE_NOT_FOUND));
        PracticeProfile profile =
                profileRepository
                        .findById(member.getId())
                        .filter(found -> found.getShareToken() != null)
                        .orElseThrow(() -> new CustomException(ErrorCode.PRACTICE_SHARE_NOT_FOUND));
        List<PracticeSkill> skills = openSkills();
        Map<Long, Long> days = daysBySkill(member.getId());
        Optional<PracticeSkill> top =
                skills.stream()
                        .filter(skill -> days.getOrDefault(skill.getId(), 0L) > 0)
                        .max(Comparator.comparingLong(skill -> days.get(skill.getId())));
        return new PracticeSummaryResponse(
                profile.getShareToken(),
                filled(skills, days, PracticeSport.BOARD),
                total(skills, PracticeSport.BOARD),
                filled(skills, days, PracticeSport.SKI),
                total(skills, PracticeSport.SKI),
                top.map(PracticeSkill::getName).orElse(null),
                top.map(skill -> days.get(skill.getId())).orElse(0L));
    }

    /** 게시글 상세 칭호. 본인이 골랐고, 기술이 열려 있고, 한 번 이상 연습했을 때만 준다. 익명 글 판단은 호출하는 쪽이 한다. */
    public Optional<PracticeTitle> findTitle(Long memberId) {
        return profileRepository
                .findWithTitle(memberId)
                .map(PracticeProfile::getTitleSkill)
                .filter(PracticeSkill::isOpen)
                .flatMap(
                        skill -> {
                            long count = stampRepository.countDays(memberId, skill.getId());
                            return count > 0
                                    ? Optional.of(new PracticeTitle(skill.getName(), count))
                                    : Optional.empty();
                        });
    }

    private List<PracticeSkill> openSkills() {
        return skillRepository.findAllByOrderBySportAscCategoryAscSortOrderAscIdAsc().stream()
                .filter(PracticeSkill::isOpen)
                .toList();
    }

    private PracticeSkill findSkill(String code) {
        return skillRepository
                .findByCode(code == null ? "" : code.strip())
                .filter(skill -> !skill.isDeleted())
                .orElseThrow(() -> new CustomException(ErrorCode.PRACTICE_SKILL_NOT_FOUND));
    }

    private Map<Long, Long> daysBySkill(Long memberId) {
        return stampRepository.countDaysBySkill(memberId).stream()
                .collect(Collectors.toMap(PracticeDays::skillId, PracticeDays::days));
    }

    private static List<PracticeProgressResponse> progress(
            List<PracticeSkill> skills, Map<Long, Long> days) {
        return skills.stream()
                .filter(skill -> days.getOrDefault(skill.getId(), 0L) > 0)
                .map(
                        skill -> {
                            long count = days.get(skill.getId());
                            return new PracticeProgressResponse(
                                    skill.getCode(), count, PracticeLevel.of(count));
                        })
                .toList();
    }

    /** 칭호를 고른 뒤 기술이 닫히거나 도장을 모두 취소하면 칭호가 붙지 않는다. 저장된 값은 그대로 둔다. */
    private static String titleCode(PracticeProfile profile, Map<Long, Long> days) {
        PracticeSkill skill = profile.getTitleSkill();
        if (skill == null || !skill.isOpen() || days.getOrDefault(skill.getId(), 0L) < 1) {
            return null;
        }
        return skill.getCode();
    }

    private static int filled(
            List<PracticeSkill> skills, Map<Long, Long> days, PracticeSport sport) {
        return (int)
                skills.stream()
                        .filter(skill -> skill.getSport() == sport)
                        .filter(skill -> days.getOrDefault(skill.getId(), 0L) > 0)
                        .count();
    }

    private static int total(List<PracticeSkill> skills, PracticeSport sport) {
        return (int) skills.stream().filter(skill -> skill.getSport() == sport).count();
    }

    private PracticeProfile lockProfile(Long memberId) {
        memberRepository
                .findByIdForUpdate(memberId)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
        return profileRepository
                .findWithTitle(memberId)
                .orElseGet(() -> profileRepository.save(new PracticeProfile(memberId)));
    }

    private Member activeMember(Long memberId) {
        return memberRepository
                .findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .orElseThrow(() -> new CustomException(ErrorCode.PRACTICE_SHARE_NOT_FOUND));
    }

    private void requireRecordable(LocalDate date) {
        LocalDate today = today();
        if (date == null
                || date.isAfter(today)
                || date.isBefore(today.minusDays(RECORDABLE_DAYS_BACK))) {
            throw new CustomException(ErrorCode.PRACTICE_STAMP_DATE_OUT_OF_RANGE);
        }
    }

    private static boolean isUuid(String value) {
        if (value == null || value.length() != 36) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(KST));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(KST));
    }
}
