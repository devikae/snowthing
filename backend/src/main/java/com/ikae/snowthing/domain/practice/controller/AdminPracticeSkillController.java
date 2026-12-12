package com.ikae.snowthing.domain.practice.controller;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.practice.dto.AdminPracticeSkillRequest;
import com.ikae.snowthing.domain.practice.dto.AdminPracticeSkillResponse;
import com.ikae.snowthing.domain.practice.entity.PracticeSkillStatus;
import com.ikae.snowthing.domain.practice.service.PracticeSkillAdminService;

import lombok.RequiredArgsConstructor;

/** 관리자 연습 스티커북 기술 관리 (IKA-124). /api/v1/admin/** 이라 관리자만 부른다. 게시판 관리(037)와 같은 모양이다. */
@RestController
@RequestMapping("/api/v1/admin/practice/skills")
@RequiredArgsConstructor
@Validated
public class AdminPracticeSkillController {

    private final PracticeSkillAdminService adminService;

    @GetMapping
    public ResponseEntity<List<AdminPracticeSkillResponse>> getSkills() {
        return ResponseEntity.ok(adminService.getSkills());
    }

    @PostMapping
    public ResponseEntity<AdminPracticeSkillResponse> create(
            @Valid @RequestBody AdminPracticeSkillRequest request) {
        return ResponseEntity.ok(adminService.create(request));
    }

    @PatchMapping("/{code}")
    public ResponseEntity<AdminPracticeSkillResponse> update(
            @PathVariable("code") String code,
            @Valid @RequestBody AdminPracticeSkillRequest request) {
        return ResponseEntity.ok(adminService.update(code, request));
    }

    @PatchMapping("/{code}/status")
    public ResponseEntity<AdminPracticeSkillResponse> changeStatus(
            @PathVariable("code") String code,
            @RequestParam("status") @NotNull PracticeSkillStatus status) {
        return ResponseEntity.ok(adminService.changeStatus(code, status));
    }

    @PostMapping("/{code}/move")
    public ResponseEntity<List<AdminPracticeSkillResponse>> move(
            @PathVariable("code") String code,
            @RequestParam("direction") @NotNull MoveDirection direction) {
        return ResponseEntity.ok(adminService.move(code, direction == MoveDirection.UP));
    }

    /** UP, DOWN 말고 다른 값이 오면 형 변환에서 400(INVALID_INPUT)으로 끝난다. */
    enum MoveDirection {
        UP,
        DOWN
    }

    @DeleteMapping("/{code}")
    public ResponseEntity<Void> delete(@PathVariable("code") String code) {
        adminService.delete(code);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{code}/restore")
    public ResponseEntity<AdminPracticeSkillResponse> restore(@PathVariable("code") String code) {
        return ResponseEntity.ok(adminService.restore(code));
    }
}
