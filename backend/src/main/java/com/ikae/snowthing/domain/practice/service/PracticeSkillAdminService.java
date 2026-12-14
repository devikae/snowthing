package com.ikae.snowthing.domain.practice.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.admin.log.AdminActionLogger;
import com.ikae.snowthing.domain.admin.log.AdminActionType;
import com.ikae.snowthing.domain.admin.log.AdminTargetType;
import com.ikae.snowthing.domain.practice.dto.AdminPracticeSkillRequest;
import com.ikae.snowthing.domain.practice.dto.AdminPracticeSkillResponse;
import com.ikae.snowthing.domain.practice.entity.PracticeCategory;
import com.ikae.snowthing.domain.practice.entity.PracticeSkill;
import com.ikae.snowthing.domain.practice.entity.PracticeSkillStatus;
import com.ikae.snowthing.domain.practice.entity.PracticeSport;
import com.ikae.snowthing.domain.practice.repository.PracticeSkillRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomAuthException;

import lombok.RequiredArgsConstructor;

/** 관리자 기술 관리. 게시판 관리(BoardService, 037)와 같은 모양이다. 기술은 코드로 가리킨다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PracticeSkillAdminService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{1,59}$");
    private static final int SORT_GAP = 10;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PracticeSkillRepository skillRepository;
    private final AdminActionLogger actionLogger;
    private final Clock clock;

    /** 삭제한 기술도 준다. 갈래, 순서, ID 순이다. */
    public List<AdminPracticeSkillResponse> getSkills() {
        return allSkills().stream().map(AdminPracticeSkillResponse::from).toList();
    }

    @Transactional
    public AdminPracticeSkillResponse create(AdminPracticeSkillRequest request) {
        String code = request.code() == null ? "" : request.code().strip();
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new CustomAuthException(ErrorCode.PRACTICE_SKILL_CODE_INVALID);
        }
        if (skillRepository.findByCode(code).isPresent()) {
            throw new CustomAuthException(ErrorCode.PRACTICE_SKILL_CODE_DUPLICATED);
        }
        PracticeSkill skill =
                PracticeSkill.builder()
                        .sport(request.sport())
                        .category(request.category())
                        .code(code)
                        .name(request.name().strip())
                        .tip1(request.tip1().strip())
                        .tip2(blankToNull(request.tip2()))
                        .tip3(blankToNull(request.tip3()))
                        .stickerImageUrl(blankToNull(request.stickerImageUrl()))
                        .sortOrder(lastOrder(request.sport(), request.category()) + SORT_GAP)
                        .status(PracticeSkillStatus.OPEN)
                        .build();
        try {
            // 두 관리자가 같은 코드를 동시에 만들면 UNIQUE 제약이 막는다. 화면에는 중복 코드로 알린다.
            skillRepository.saveAndFlush(skill);
        } catch (DataIntegrityViolationException e) {
            throw new CustomAuthException(ErrorCode.PRACTICE_SKILL_CODE_DUPLICATED);
        }
        actionLogger.record(
                AdminActionType.PRACTICE_SKILL_CREATE, AdminTargetType.PRACTICE_SKILL, code, null);
        return AdminPracticeSkillResponse.from(skill);
    }

    /** 종목이나 갈래를 바꾸면 새 스티커북의 맨 뒤로 보낸다. */
    @Transactional
    public AdminPracticeSkillResponse update(String code, AdminPracticeSkillRequest request) {
        PracticeSkill skill = findSkill(code);
        if (skill.getSport() != request.sport() || skill.getCategory() != request.category()) {
            skill.changeSortOrder(lastOrder(request.sport(), request.category()) + SORT_GAP);
        }
        skill.update(
                request.sport(),
                request.category(),
                request.name().strip(),
                request.tip1().strip(),
                blankToNull(request.tip2()),
                blankToNull(request.tip3()),
                blankToNull(request.stickerImageUrl()));
        actionLogger.record(
                AdminActionType.PRACTICE_SKILL_UPDATE,
                AdminTargetType.PRACTICE_SKILL,
                skill.getCode(),
                null);
        return AdminPracticeSkillResponse.from(skill);
    }

    @Transactional
    public AdminPracticeSkillResponse changeStatus(String code, PracticeSkillStatus status) {
        PracticeSkill skill = findSkill(code);
        if (skill.isDeleted()) {
            throw new CustomAuthException(ErrorCode.PRACTICE_SKILL_NOT_FOUND);
        }
        skill.changeStatus(status);
        actionLogger.record(
                AdminActionType.PRACTICE_SKILL_STATUS,
                AdminTargetType.PRACTICE_SKILL,
                skill.getCode(),
                status.name());
        return AdminPracticeSkillResponse.from(skill);
    }

    /** 같은 스티커북(종목과 갈래)에서 바로 위나 아래 기술(삭제한 기술 제외)과 순서를 맞바꾼다. 끝에 있으면 그대로 둔다. */
    @Transactional
    public List<AdminPracticeSkillResponse> move(String code, boolean up) {
        PracticeSkill skill = findSkill(code);
        List<PracticeSkill> active =
                allSkills().stream()
                        .filter(found -> found.sameBook(skill))
                        .filter(found -> !found.isDeleted())
                        .toList();
        int index = active.indexOf(skill);
        int neighborIndex = up ? index - 1 : index + 1;
        if (index < 0 || neighborIndex < 0 || neighborIndex >= active.size()) {
            return getSkills();
        }
        PracticeSkill neighbor = active.get(neighborIndex);
        int skillOrder = skill.getSortOrder();
        int neighborOrder = neighbor.getSortOrder();
        if (skillOrder == neighborOrder) {
            // 순서 값이 같으면 ID 순으로 놓였던 것이다. 맞바꿔도 그대로라 한 칸 차이를 만든다.
            neighborOrder = up ? skillOrder - 1 : skillOrder + 1;
        }
        skill.changeSortOrder(neighborOrder);
        neighbor.changeSortOrder(skillOrder);
        actionLogger.record(
                AdminActionType.PRACTICE_SKILL_MOVE,
                AdminTargetType.PRACTICE_SKILL,
                skill.getCode(),
                up ? "UP" : "DOWN");
        return getSkills();
    }

    /** 소프트 삭제. 사이트에서는 닫기와 같고, 기존 도장은 남는다. */
    @Transactional
    public void delete(String code) {
        PracticeSkill skill = findSkill(code);
        if (skill.isDeleted()) {
            return;
        }
        skill.delete(LocalDateTime.now(clock.withZone(KST)));
        actionLogger.record(
                AdminActionType.PRACTICE_SKILL_DELETE,
                AdminTargetType.PRACTICE_SKILL,
                skill.getCode(),
                null);
    }

    @Transactional
    public AdminPracticeSkillResponse restore(String code) {
        PracticeSkill skill = findSkill(code);
        if (skill.isDeleted()) {
            skill.restore();
            actionLogger.record(
                    AdminActionType.PRACTICE_SKILL_RESTORE,
                    AdminTargetType.PRACTICE_SKILL,
                    skill.getCode(),
                    null);
        }
        return AdminPracticeSkillResponse.from(skill);
    }

    private List<PracticeSkill> allSkills() {
        return skillRepository.findAllByOrderBySportAscCategoryAscSortOrderAscIdAsc();
    }

    private int lastOrder(PracticeSport sport, PracticeCategory category) {
        return allSkills().stream()
                .filter(skill -> skill.getSport() == sport && skill.getCategory() == category)
                .mapToInt(PracticeSkill::getSortOrder)
                .max()
                .orElse(0);
    }

    private PracticeSkill findSkill(String code) {
        return skillRepository
                .findByCode(code)
                .orElseThrow(() -> new CustomAuthException(ErrorCode.PRACTICE_SKILL_NOT_FOUND));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
