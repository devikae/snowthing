package com.ikae.snowthing.domain.aianswer.controller;

import java.util.concurrent.CompletableFuture;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.aianswer.dto.AiAnswerRequest;
import com.ikae.snowthing.domain.aianswer.dto.AiAnswerResponse;
import com.ikae.snowthing.domain.aianswer.service.AiAnswerService;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/ai/answers")
@RequiredArgsConstructor
public class AiAnswerController {

    private final AiAnswerService aiAnswerService;

    /** LLM을 기다리는 동안 Tomcat 스레드를 잡지 않도록 future를 돌려준다. */
    @PostMapping
    public CompletableFuture<AiAnswerResponse> answer(
            @RequestBody AiAnswerRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return aiAnswerService.answer(request, userDetails);
    }
}
