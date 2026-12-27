package com.ikae.snowthing.domain.aianswer.service;

/** LLM에 넘길 근거 하나. 색인 사본이 아니라 방금 다시 읽은 원문이다. */
record AnswerEvidence(String evidenceId, String hash, String title, String url, String text) {}
