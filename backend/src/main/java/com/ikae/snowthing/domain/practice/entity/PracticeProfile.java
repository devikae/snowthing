package com.ikae.snowthing.domain.practice.entity;

import java.util.UUID;

import jakarta.persistence.*;

import com.ikae.snowthing.global.common.BaseTimeEntity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원의 대표 칭호와 공유 토큰. 칭호를 고르거나 공유를 켤 때 처음 만든다. 토큰이 NULL이면 공유가 꺼진 것이다. */
@Entity
@Table(
        name = "practice_profile",
        uniqueConstraints = {
            @UniqueConstraint(name = "uk_practice_profile_share_token", columnNames = "share_token")
        },
        indexes = {
            @Index(name = "idx_practice_profile_title_skill", columnList = "title_skill_id")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PracticeProfile extends BaseTimeEntity {

    @Id
    @Column(name = "member_id")
    private Long memberId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "title_skill_id")
    private PracticeSkill titleSkill;

    @Column(name = "share_token", length = 36, columnDefinition = "CHAR(36)")
    private String shareToken;

    public PracticeProfile(Long memberId) {
        this.memberId = memberId;
    }

    public void chooseTitle(PracticeSkill skill) {
        this.titleSkill = skill;
    }

    /** 이미 켜져 있으면 같은 토큰을 둔다. 끈 뒤 다시 켜면 새 토큰이라 예전 링크가 되살아나지 않는다. */
    public String enableShare() {
        if (shareToken == null) {
            shareToken = UUID.randomUUID().toString();
        }
        return shareToken;
    }

    public void disableShare() {
        shareToken = null;
    }
}
