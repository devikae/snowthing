package com.ikae.snowthing.domain.firstcome.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 선착순 이벤트 (081, IKA-231). 만든 뒤에는 바꾸지 않는다. 신청 중에 정원이 바뀌면 레디스가 센 당첨 수와 어긋난다.
 *
 * <p>시각은 KST다. {@code opensAt} 이상, {@code closesAt} 미만에 신청을 받는다.
 */
@Entity
@Table(
        name = "first_come_event",
        indexes =
                @Index(
                        name = "idx_first_come_event_opens",
                        columnList = "opens_at, first_come_event_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FirstComeEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "first_come_event_id")
    private Long id;

    @Column(name = "title", nullable = false, length = 100)
    private String title;

    @Column(name = "capacity", nullable = false)
    private int capacity;

    @Column(name = "opens_at", nullable = false)
    private LocalDateTime opensAt;

    @Column(name = "closes_at", nullable = false)
    private LocalDateTime closesAt;

    /** 이 시각 전에 가입한 회원만 신청한다. 공지 뒤 새로 만든 계정을 막는다. */
    @Column(name = "joined_before", nullable = false)
    private LocalDateTime joinedBefore;

    @Column(name = "created_by_member_id")
    private Long createdByMemberId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public FirstComeEvent(
            String title,
            int capacity,
            LocalDateTime opensAt,
            LocalDateTime closesAt,
            LocalDateTime joinedBefore,
            Long createdByMemberId,
            LocalDateTime now) {
        this.title = title;
        this.capacity = capacity;
        this.opensAt = opensAt;
        this.closesAt = closesAt;
        this.joinedBefore = joinedBefore;
        this.createdByMemberId = createdByMemberId;
        this.createdAt = now;
        this.updatedAt = now;
    }
}
