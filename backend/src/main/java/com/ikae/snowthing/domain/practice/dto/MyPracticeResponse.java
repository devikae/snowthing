package com.ikae.snowthing.domain.practice.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 내 스티커북.
 *
 * @param today KST 오늘
 * @param practicedDays 연습한 서로 다른 날 수(하루에 기술 여러 개를 찍어도 하루)
 * @param recordableFrom 도장을 찍거나 취소할 수 있는 가장 이른 날짜
 * @param recentStamps recordableFrom부터 오늘까지 찍은 도장
 * @param titleSkillCode 대표 칭호. 고르지 않았거나 칭호 조건을 잃으면 null
 * @param shareToken 공유가 꺼져 있으면 null
 */
public record MyPracticeResponse(
        LocalDate today,
        LocalDate recordableFrom,
        long practicedDays,
        List<PracticeProgressResponse> progress,
        List<PracticeStampResponse> recentStamps,
        String titleSkillCode,
        String shareToken) {}
