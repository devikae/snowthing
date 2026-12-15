package com.ikae.snowthing.domain.firstcome.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 선착순 당첨 기록 (081, IKA-231). 신청 API가 아니라 레디스 스트림 소비자가 쓴다. 당첨을 정하는 것은 레디스이고, 이 표는 그 결과를 오래 남기는 곳이다.
 *
 * <p>(이벤트, 회원) 유니크로 같은 당첨이 두 번 전달돼도 한 행만 남는다. (이벤트, 순번) 유니크는 레디스가 같은 순번을 다시 내준 경우를 막는다.
 */
@Entity
@Table(
        name = "first_come_winner",
        uniqueConstraints = {
            @UniqueConstraint(
                    name = "uk_first_come_winner_member",
                    columnNames = {"first_come_event_id", "member_id"}),
            @UniqueConstraint(
                    name = "uk_first_come_winner_rank",
                    columnNames = {"first_come_event_id", "win_rank"})
        },
        indexes =
                @Index(
                        name = "idx_first_come_winner_member",
                        columnList = "member_id, first_come_winner_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FirstComeWinner {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "first_come_winner_id")
    private Long id;

    @Column(name = "first_come_event_id", nullable = false)
    private Long eventId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "win_rank", nullable = false)
    private int winRank;

    @Column(name = "won_at", nullable = false)
    private LocalDateTime wonAt;

    @Column(name = "stream_entry_id", nullable = false, length = 40)
    private String streamEntryId;

    @Column(name = "recorded_at", nullable = false)
    private LocalDateTime recordedAt;

    public FirstComeWinner(
            Long eventId,
            Long memberId,
            int winRank,
            LocalDateTime wonAt,
            String streamEntryId,
            LocalDateTime recordedAt) {
        this.eventId = eventId;
        this.memberId = memberId;
        this.winRank = winRank;
        this.wonAt = wonAt;
        this.streamEntryId = streamEntryId;
        this.recordedAt = recordedAt;
    }
}
