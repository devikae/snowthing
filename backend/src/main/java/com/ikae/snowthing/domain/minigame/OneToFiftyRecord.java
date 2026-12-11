package com.ikae.snowthing.domain.minigame;

import java.time.LocalDateTime;

import jakarta.persistence.*;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 링크로만 여는 1to50 게임 기록 (073). 오늘(KST) 기록만 보여 주고 지난 기록은 매일 지운다. */
@Entity
@Table(
        name = "one_to_fifty_record",
        indexes =
                @Index(
                        name = "idx_one_to_fifty_record_created_time",
                        columnList = "created_at, time_ms"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OneToFiftyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "one_to_fifty_record_id")
    private Long id;

    @Column(name = "name", nullable = false, length = 10)
    private String name;

    @Column(name = "time_ms", nullable = false)
    private int timeMs;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public OneToFiftyRecord(String name, int timeMs, LocalDateTime createdAt) {
        this.name = name;
        this.timeMs = timeMs;
        this.createdAt = createdAt;
    }
}
