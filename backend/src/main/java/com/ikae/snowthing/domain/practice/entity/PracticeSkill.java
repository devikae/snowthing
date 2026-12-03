package com.ikae.snowthing.domain.practice.entity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.*;

import com.ikae.snowthing.global.common.BaseTimeEntity;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 연습 스티커북 기술 하나와 팁 3줄. 운영 DDL: 071_migration_practice_stickerbook.sql */
@Entity
@Table(
        name = "practice_skill",
        uniqueConstraints = {
            @UniqueConstraint(name = "uk_practice_skill_code", columnNames = "code")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PracticeSkill extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "practice_skill_id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, columnDefinition = "VARCHAR(10)")
    private PracticeSport sport;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, columnDefinition = "VARCHAR(20)")
    private PracticeCategory category;

    @Column(nullable = false, length = 60)
    private String code;

    @Column(nullable = false, length = 40)
    private String name;

    @Column(name = "tip_1", nullable = false, length = 200)
    private String tip1;

    @Column(name = "tip_2", length = 200)
    private String tip2;

    @Column(name = "tip_3", length = 200)
    private String tip3;

    @Column(name = "sticker_image_url", length = 500)
    private String stickerImageUrl;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, columnDefinition = "VARCHAR(10)")
    private PracticeSkillStatus status;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Builder
    private PracticeSkill(
            PracticeSport sport,
            PracticeCategory category,
            String code,
            String name,
            String tip1,
            String tip2,
            String tip3,
            String stickerImageUrl,
            int sortOrder,
            PracticeSkillStatus status) {
        this.sport = sport != null ? sport : PracticeSport.BOARD;
        this.category = category;
        this.code = code;
        this.name = name;
        this.tip1 = tip1;
        this.tip2 = tip2;
        this.tip3 = tip3;
        this.stickerImageUrl = stickerImageUrl;
        this.sortOrder = sortOrder;
        this.status = status != null ? status : PracticeSkillStatus.OPEN;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    /** 사이트에 보이고 새 도장을 받는 기술. 닫기와 소프트 삭제는 사이트에서 같은 뜻이다. */
    public boolean isOpen() {
        return status == PracticeSkillStatus.OPEN && !isDeleted();
    }

    public List<String> tips() {
        List<String> tips = new ArrayList<>(3);
        for (String tip : new String[] {tip1, tip2, tip3}) {
            if (tip != null && !tip.isBlank()) {
                tips.add(tip);
            }
        }
        return List.copyOf(tips);
    }

    /** 같은 종목, 같은 갈래(한 권의 스티커북)에 있는지. 순서 이동의 범위다. */
    public boolean sameBook(PracticeSkill other) {
        return sport == other.sport && category == other.category;
    }

    public void update(
            PracticeSport sport,
            PracticeCategory category,
            String name,
            String tip1,
            String tip2,
            String tip3,
            String stickerImageUrl) {
        this.sport = sport;
        this.category = category;
        this.name = name;
        this.tip1 = tip1;
        this.tip2 = tip2;
        this.tip3 = tip3;
        this.stickerImageUrl = stickerImageUrl;
    }

    public void changeStatus(PracticeSkillStatus status) {
        this.status = status;
    }

    public void changeSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public void delete(LocalDateTime now) {
        this.deletedAt = now;
    }

    /** 게시판 복구(037)처럼 닫힌 채로 되살린다. 확인한 뒤 관리자가 연다. */
    public void restore() {
        this.deletedAt = null;
        this.status = PracticeSkillStatus.HIDDEN;
    }
}
