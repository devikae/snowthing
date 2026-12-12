package com.ikae.snowthing.domain.practice.dto;

import java.util.List;

import com.ikae.snowthing.domain.practice.entity.PracticeCategory;
import com.ikae.snowthing.domain.practice.entity.PracticeSkill;
import com.ikae.snowthing.domain.practice.entity.PracticeSport;

/** 공개 기술 카드. stickerImageUrl이 null이면 프론트가 임시 배지를 그린다. */
public record PracticeSkillResponse(
        String code,
        PracticeSport sport,
        PracticeCategory category,
        String name,
        List<String> tips,
        String stickerImageUrl) {

    public static PracticeSkillResponse from(PracticeSkill skill) {
        return new PracticeSkillResponse(
                skill.getCode(),
                skill.getSport(),
                skill.getCategory(),
                skill.getName(),
                skill.tips(),
                skill.getStickerImageUrl());
    }
}
