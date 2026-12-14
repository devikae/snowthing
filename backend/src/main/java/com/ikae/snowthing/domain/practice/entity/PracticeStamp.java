package com.ikae.snowthing.domain.practice.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

import jakarta.persistence.*;

import com.ikae.snowthing.domain.member.entity.Member;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원이 기술 하나를 연습한 날 하나. (회원, 기술, 날짜) 유니크라 같은 날 여러 번 눌러도 하루로 센다. 쓰기는 저장소의 INSERT ... ON DUPLICATE
 * KEY로 하고, 이 엔티티는 읽기와 테스트 스키마 생성에 쓴다.
 */
@Entity
@Table(
        name = "practice_stamp",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_practice_stamp_member_skill_day",
                    columnNames = {"member_id", "practice_skill_id", "practiced_on"})
        },
        indexes = {@Index(name = "idx_practice_stamp_skill", columnList = "practice_skill_id")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PracticeStamp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "practice_stamp_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "practice_skill_id", nullable = false)
    private PracticeSkill skill;

    @Column(name = "practiced_on", nullable = false)
    private LocalDate practicedOn;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
