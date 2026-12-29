package com.ikae.snowthing.domain.firstcome.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.firstcome.dto.FirstComeEntryResponse;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeEventResponse;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeMyResultResponse;
import com.ikae.snowthing.domain.firstcome.service.FirstComeService;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 선착순 이벤트 (IKA-231). 상태 조회는 공개, 신청과 내 결과는 로그인한 회원만 쓴다.
 *
 * <p>신청은 당첨이든 정원 참이든 200으로 결과를 돌려준다. 앱이 결과 화면을 한 곳에서 그리게 하려는 것이다.
 */
@RestController
@RequestMapping("/api/v1/first-come-events")
public class FirstComeController {

    private final FirstComeService firstComeService;

    public FirstComeController(FirstComeService firstComeService) {
        this.firstComeService = firstComeService;
    }

    @GetMapping("/{eventId}")
    public ResponseEntity<FirstComeEventResponse> status(@PathVariable long eventId) {
        return ResponseEntity.ok(firstComeService.status(eventId));
    }

    @PostMapping("/{eventId}/entries")
    public ResponseEntity<FirstComeEntryResponse> enter(
            @PathVariable long eventId, @AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.ok(firstComeService.enter(eventId, memberId(user)));
    }

    @GetMapping("/{eventId}/me")
    public ResponseEntity<FirstComeMyResultResponse> myResult(
            @PathVariable long eventId, @AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.ok(firstComeService.myResult(eventId, memberId(user)));
    }

    private static long memberId(CustomUserDetails user) {
        if (user == null || user.getMemberId() == null) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        return user.getMemberId();
    }
}
