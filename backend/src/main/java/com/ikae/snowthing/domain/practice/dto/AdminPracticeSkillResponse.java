package com.ikae.snowthing.domain.practice.dto;

import java.time.LocalDateTime;

import com.ikae.snowthing.domain.practice.entity.PracticeCategory;
import com.ikae.snowthing.domain.practice.entity.PracticeSkill;
import com.ikae.snowthing.domain.practice.entity.PracticeSkillStatus;
import com.ikae.snowthing.domain.practice.entity.PracticeSport;

public record AdminPracticeSkillResponse(
        String code,
        PracticeSport sport,
        PracticeCategory category,
        String name,
        String tip1,
        String tip2,
        String tip3,
        String stickerImageUrl,
        int sortOrder,
        PracticeSkillStatus status,
        LocalDateTime deletedAt) {

    public static AdminPracticeSkillResponse from(PracticeSkill skill) {
        return new AdminPracticeSkillResponse(
                skill.getCode(),
                skill.getSport(),
                skill.getCategory(),
                skill.getName(),
                skill.getTip1(),
                skill.getTip2(),
                skill.getTip3(),
                skill.getStickerImageUrl(),
                skill.getSortOrder(),
                skill.getStatus(),
                skill.getDeletedAt());
    }
}
