package com.ikae.snowthing.domain.practice.controller;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.practice.dto.MyPracticeResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeShareTokenResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeSkillResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeStampRequest;
import com.ikae.snowthing.domain.practice.dto.PracticeSummaryResponse;
import com.ikae.snowthing.domain.practice.dto.PracticeTitleRequest;
import com.ikae.snowthing.domain.practice.dto.SharedPracticeResponse;
import com.ikae.snowthing.domain.practice.service.PracticeService;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;

/** 연습 스티커북 (IKA-124). 기술 목록, 공유, 요약은 공개이고 /me는 로그인한 회원만 부른다. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PracticeController {

    private final PracticeService practiceService;

    /** 프론트 서버가 60초 캐시로 받는다. 응답은 누구에게나 같다. */
    @GetMapping("/practice/skills")
    public ResponseEntity<List<PracticeSkillResponse>> getSkills() {
        return ResponseEntity.ok(practiceService.getOpenSkills());
    }

    @GetMapping("/practice/me")
    public ResponseEntity<MyPracticeResponse> getMine(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practiceService.getMine(memberId(userDetails)));
    }

    @PostMapping("/practice/me/stamps")
    public ResponseEntity<MyPracticeResponse> stamp(
            @Valid @RequestBody PracticeStampRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(practiceService.stamp(memberId(userDetails), request));
    }

    @DeleteMapping("/practice/me/stamps/{skillCode}/{date}")
    public ResponseEntity<MyPracticeResponse> cancel(
            @PathVariable String skillCode,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(practiceService.cancel(memberId(userDetails), skillCode, date));
    }

    @PutMapping("/practice/me/title")
    public ResponseEntity<MyPracticeResponse> chooseTitle(
            @Valid @RequestBody PracticeTitleRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(
                practiceService.chooseTitle(memberId(userDetails), request.skillCode()));
    }

    @PutMapping("/practice/me/share")
    public ResponseEntity<PracticeShareTokenResponse> enableShare(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(practiceService.enableShare(memberId(userDetails)));
    }

    @DeleteMapping("/practice/me/share")
    public ResponseEntity<Void> disableShare(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        practiceService.disableShare(memberId(userDetails));
        return ResponseEntity.noContent().build();
    }

    /** 공개 스티커북. 공유를 끄면 바로 404가 나야 하므로 캐시하지 않는다. */
    @GetMapping("/practice-shares/{shareToken}")
    public ResponseEntity<SharedPracticeResponse> getShared(@PathVariable String shareToken) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practiceService.getShared(shareToken));
    }

    /** 닉네임 메뉴의 스티커북 한 줄. 공유를 끄면 바로 사라져야 하므로 캐시하지 않는다. */
    @GetMapping("/practice/members/{memberPublicId}/summary")
    public ResponseEntity<PracticeSummaryResponse> getSummary(@PathVariable String memberPublicId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practiceService.getSummary(memberPublicId));
    }

    private static Long memberId(CustomUserDetails userDetails) {
        if (userDetails == null || userDetails.getMember() == null) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        return userDetails.getMember().getId();
    }
}
