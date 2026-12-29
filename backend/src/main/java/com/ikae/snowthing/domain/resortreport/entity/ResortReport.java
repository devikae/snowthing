package com.ikae.snowthing.domain.resortreport.entity;

import java.time.LocalDateTime;

import jakarta.persistence.*;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(
        name = "resort_report",
        indexes = {
            @Index(
                    name = "idx_resort_report_status_created",
                    columnList = "status, created_at DESC, report_id DESC"),
            @Index(
                    name = "idx_resort_report_resort_status_created",
                    columnList = "resort_id, status, created_at DESC, report_id DESC"),
            @Index(
                    name = "idx_resort_report_member_created",
                    columnList = "member_id, created_at DESC"),
            @Index(
                    name = "idx_resort_report_partner_key_created",
                    columnList = "partner_user_key, created_at")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ResortReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "report_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resort_id", nullable = false)
    private Resort resort;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member author;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private ResortReportSource source;

    /** 파트너 미연결 사용자의 키(파트너 쪽 사용자 ID의 해시). 회원 제보는 null. */
    @Column(
            name = "partner_user_key",
            length = 64,
            columnDefinition = "VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String partnerUserKey;

    @Column(name = "content", nullable = false, length = 100)
    private String content;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ResortReportStatus status;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    /** 눈팅 회원의 제보. */
    @Builder
    public ResortReport(Resort resort, Member author, String content, LocalDateTime createdAt) {
        this(resort, author, ResortReportSource.SNOWTHING, null, content, createdAt);
        if (author == null) {
            throw new CustomException(ErrorCode.MEMBER_NOT_FOUND);
        }
    }

    private ResortReport(
            Resort resort,
            Member author,
            ResortReportSource source,
            String partnerUserKey,
            String content,
            LocalDateTime createdAt) {
        if (resort == null || !resort.isActive()) {
            throw new CustomException(ErrorCode.RESORT_NOT_FOUND);
        }
        this.resort = resort;
        this.author = author;
        this.source = source;
        this.partnerUserKey = partnerUserKey;
        this.content = validateAndNormalizeContent(content);
        this.createdAt = createdAt != null ? createdAt : LocalDateTime.now();
        this.status = ResortReportStatus.NORMAL;
    }

    /** 파트너 앱에서 눈팅 계정을 연결하지 않은 사용자의 제보(IKA-234 후속). 회원이 없고 파트너 사용자 키가 있다. */
    public static ResortReport partnerGuest(
            Resort resort,
            ResortReportSource source,
            String partnerUserKey,
            String content,
            LocalDateTime createdAt) {
        if (source == null
                || !source.isPartner()
                || partnerUserKey == null
                || partnerUserKey.isBlank()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        return new ResortReport(resort, null, source, partnerUserKey, content, createdAt);
    }

    /** 화면에 보일 작성자. 파트너 미연결 사용자는 출처 이름, 탈퇴 회원은 탈퇴 표시. */
    public String authorDisplayName() {
        if (author == null) {
            return source.getAuthorName();
        }
        return author.isWithdrawn() ? Member.WITHDRAWN_NICKNAME : author.getNickname();
    }

    /** 이 회원이 쓴 제보인지. 파트너 미연결 사용자의 제보는 어떤 회원의 것도 아니다. */
    public boolean isWrittenBy(Long memberId) {
        return author != null && memberId != null && memberId.equals(author.getId());
    }

    public void softDelete(LocalDateTime deletedAt) {
        this.status = ResortReportStatus.DELETED;
        this.deletedAt = deletedAt;
    }

    public void changeModerationStatus(ResortReportStatus status) {
        this.status = status;
        this.deletedAt = null;
    }

    public boolean isDeleted() {
        return status == ResortReportStatus.DELETED;
    }

    private static String validateAndNormalizeContent(String rawContent) {
        if (rawContent == null) {
            throw new CustomException(ErrorCode.INVALID_RESORT_REPORT_CONTENT);
        }
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty() || trimmed.length() > 100) {
            throw new CustomException(ErrorCode.INVALID_RESORT_REPORT_CONTENT);
        }
        return trimmed;
    }
}
