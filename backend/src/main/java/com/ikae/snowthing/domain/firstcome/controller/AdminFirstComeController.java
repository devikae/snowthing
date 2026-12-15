package com.ikae.snowthing.domain.firstcome.controller;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.firstcome.dto.FirstComeEventCreateRequest;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeEventResponse;
import com.ikae.snowthing.domain.firstcome.dto.FirstComeWinnerResponse;
import com.ikae.snowthing.domain.firstcome.service.FirstComeAdminService;
import com.ikae.snowthing.global.security.CustomUserDetails;

/** 선착순 이벤트 관리 (IKA-231). 권한은 SecurityConfig가 /api/v1/admin/ 아래 전체를 ROLE_ADMIN으로 막는다. */
@RestController
@RequestMapping("/api/v1/admin/first-come-events")
public class AdminFirstComeController {

    private final FirstComeAdminService adminService;

    public AdminFirstComeController(FirstComeAdminService adminService) {
        this.adminService = adminService;
    }

    @PostMapping
    public ResponseEntity<FirstComeEventResponse> create(
            @Valid @RequestBody FirstComeEventCreateRequest request,
            @AuthenticationPrincipal CustomUserDetails user) {
        Long id = adminService.create(request, user == null ? null : user.getMemberId());
        return ResponseEntity.created(URI.create("/api/v1/first-come-events/" + id))
                .body(adminService.get(id));
    }

    @GetMapping("/{eventId}/winners")
    public ResponseEntity<List<FirstComeWinnerResponse>> winners(@PathVariable long eventId) {
        return ResponseEntity.ok(adminService.winners(eventId));
    }
}
