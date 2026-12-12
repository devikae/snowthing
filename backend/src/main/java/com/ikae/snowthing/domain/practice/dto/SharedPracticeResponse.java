package com.ikae.snowthing.domain.practice.dto;

import java.util.List;

/**
 * 공유한 스티커북. 언제 리조트에 있었는지 드러나지 않게 도장 날짜는 담지 않는다.
 *
 * @param practicedDays 연습한 서로 다른 날 수(하루에 기술 여러 개를 찍어도 하루)
 */
public record SharedPracticeResponse(
        String nickname,
        String profileImageUrl,
        long practicedDays,
        List<PracticeProgressResponse> progress,
        List<PracticeTitleItem> titles,
        String titleSkillCode) {}
