package com.ikae.snowthing.domain.practice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.ikae.snowthing.domain.admin.dto.BannerUrlPolicy;
import com.ikae.snowthing.domain.practice.entity.PracticeCategory;
import com.ikae.snowthing.domain.practice.entity.PracticeSport;

/** 기술 추가와 수정. code는 추가할 때만 쓰고 수정에서는 무시한다. 스티커 그림은 배너처럼 주소를 받는다. */
public record AdminPracticeSkillRequest(
        @Size(max = 60) String code,
        @NotNull PracticeSport sport,
        @NotNull PracticeCategory category,
        @NotBlank @Size(max = 40) String name,
        @NotBlank @Size(max = 200) String tip1,
        @Size(max = 200) String tip2,
        @Size(max = 200) String tip3,
        @Size(max = BannerUrlPolicy.MAX_LENGTH)
                @Pattern(regexp = BannerUrlPolicy.REGEXP, message = BannerUrlPolicy.MESSAGE)
                String stickerImageUrl) {}
