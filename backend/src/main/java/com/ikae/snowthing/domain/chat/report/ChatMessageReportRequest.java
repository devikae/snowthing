package com.ikae.snowthing.domain.chat.report;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.ikae.snowthing.domain.contentreport.entity.ReportReason;

/** 라이브톡 메시지 신고 (IKA-151). 사유는 글, 댓글 신고와 같은 목록을 쓴다. */
public record ChatMessageReportRequest(
        @NotNull ReportReason reason, @Size(max = 500) String detail) {}
