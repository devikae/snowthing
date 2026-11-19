package com.ikae.snowthing.domain.avatar.controller;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.avatar.dto.AvatarCardResponse;
import com.ikae.snowthing.domain.avatar.dto.AvatarSaveRequest;
import com.ikae.snowthing.domain.avatar.dto.AvatarSaveResponse;
import com.ikae.snowthing.domain.avatar.dto.AvatarWardrobeResponse;
import com.ikae.snowthing.domain.avatar.service.AvatarService;
import com.ikae.snowthing.domain.member.service.ProfileActionRateLimiter;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/members")
@RequiredArgsConstructor
public class AvatarController {
    private final AvatarService avatarService;
    private final ProfileActionRateLimiter rateLimiter;

    @GetMapping("/me/avatar/wardrobe")
    public ResponseEntity<AvatarWardrobeResponse> wardrobe(
            @AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.ok(avatarService.wardrobe(user.getUsername()));
    }

    @PutMapping("/me/avatar")
    public ResponseEntity<AvatarSaveResponse> save(
            @AuthenticationPrincipal CustomUserDetails user,
            @Valid @RequestBody AvatarSaveRequest request) {
        rateLimiter.check(user.getUsername(), ProfileActionRateLimiter.Action.AVATAR);
        return ResponseEntity.ok(avatarService.save(user.getUsername(), request.items()));
    }

    @PutMapping("/me/avatar/profile")
    public ResponseEntity<AvatarSaveResponse> useAsProfile(
            @AuthenticationPrincipal CustomUserDetails user) {
        rateLimiter.check(user.getUsername(), ProfileActionRateLimiter.Action.AVATAR);
        return ResponseEntity.ok(avatarService.useAsProfile(user.getUsername()));
    }

    @GetMapping("/{publicId}/avatar-card")
    public ResponseEntity<AvatarCardResponse> card(@PathVariable String publicId) {
        return ResponseEntity.ok(avatarService.card(publicId));
    }
}
