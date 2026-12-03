package com.ikae.snowthing.domain.practice.dto;

/**
 * 닉네임 메뉴에 붙는 스티커북 한 줄. 공유를 켠 회원만 준다. 종목별로 칠해진 스티커 수와 전체 칸 수를 준다.
 *
 * @param topSkillName 가장 많이 연습한 열린 기술. 없으면 null
 */
public record PracticeSummaryResponse(
        String shareToken,
        int boardFilled,
        int boardTotal,
        int skiFilled,
        int skiTotal,
        String topSkillName,
        long topSkillDays) {}
