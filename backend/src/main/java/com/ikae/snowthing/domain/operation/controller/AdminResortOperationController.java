package com.ikae.snowthing.domain.operation.controller;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.operation.dto.ResortOperationBoardResponse;
import com.ikae.snowthing.domain.operation.dto.ResortOperationResponse;
import com.ikae.snowthing.domain.operation.dto.ResortOperationUpdateRequest;
import com.ikae.snowthing.domain.operation.service.ResortOperationService;

import lombok.RequiredArgsConstructor;

/** 리프트와 슬로프 운행 상태 입력 (IKA-233). 권한은 SecurityConfig가 /api/v1/admin/ 아래 전체를 ROLE_ADMIN으로 막는다. */
@RestController
@RequestMapping("/api/v1/admin/resort-operations")
@RequiredArgsConstructor
public class AdminResortOperationController {

    private final ResortOperationService service;

    @GetMapping
    public ResponseEntity<ResortOperationBoardResponse> getBoard() {
        return ResponseEntity.ok(service.getBoard());
    }

    @GetMapping("/{resortCode}")
    public ResponseEntity<ResortOperationResponse> getResort(@PathVariable String resortCode) {
        return ResponseEntity.ok(service.getResort(resortCode, true));
    }

    @PutMapping("/{resortCode}")
    public ResponseEntity<ResortOperationResponse> update(
            @PathVariable String resortCode,
            @Valid @RequestBody ResortOperationUpdateRequest request) {
        return ResponseEntity.ok(service.update(resortCode, request));
    }
}
