package com.ikae.snowthing.domain.practice.dto;

import java.util.List;

/** 공유한 스티커북. 언제 리조트에 있었는지 드러나지 않게 도장 날짜는 담지 않는다. */
public record SharedPracticeResponse(
        String nickname,
        String profileImageUrl,
        List<PracticeProgressResponse> progress,
        List<PracticeTitleItem> titles,
        String titleSkillCode) {}
