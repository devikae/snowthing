package com.ikae.snowthing.domain.practice.dto;

/**
 * 닉네임 메뉴에 붙는 스티커북 한 줄. 공유를 켠 회원만 준다.
 *
 * @param topSkillName 가장 많이 연습한 열린 기술. 없으면 null
 */
public record PracticeSummaryResponse(
        String shareToken,
        int ridingFilled,
        int ridingTotal,
        int trickFilled,
        int trickTotal,
        String topSkillName,
        long topSkillDays) {}
