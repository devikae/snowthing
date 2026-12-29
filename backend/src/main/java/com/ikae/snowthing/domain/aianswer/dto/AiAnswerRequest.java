package com.ikae.snowthing.domain.aianswer.dto;

/**
 * @param scope PUBLIC 또는 MINE. 비어 있으면 PUBLIC. 회원 ID는 받지 않는다. 인증 정보에서만 가져온다
 */
public record AiAnswerRequest(String question, String scope) {}
