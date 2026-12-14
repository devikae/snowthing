package com.ikae.snowthing.domain.point.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.point.dto.MyPointResponse;
import com.ikae.snowthing.domain.point.lookup.PointBalanceClient;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;

/**
 * 내 포인트 조회(IKA-132). 경로는 회원 API(/api/v1/members/me/...) 아래에 두되, 회원 컨트롤러와 의존성을 섞지 않으려고 포인트 도메인에 따로
 * 둔다. 로그인은 SecurityConfig의 기본 규칙(anyRequest authenticated)이 확인한다.
 *
 * <p>포인트 서비스가 실패해도 200으로 {balance: null, available: false}를 돌려준다. 화면이 오류로 깨지지 않고 "잠시 후 다시 확인"을 보이게
 * 한다.
 */
@RestController
@RequestMapping("/api/v1/members")
@RequiredArgsConstructor
public class MemberPointController {

    private final PointBalanceClient pointBalanceClient;

    @GetMapping("/me/points")
    public ResponseEntity<MyPointResponse> getMyPoints(
            @AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.ok(pointBalanceClient.fetch(user.getMemberId()));
    }
}
