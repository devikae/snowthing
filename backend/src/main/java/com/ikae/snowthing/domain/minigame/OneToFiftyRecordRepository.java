package com.ikae.snowthing.domain.minigame;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface OneToFiftyRecordRepository extends JpaRepository<OneToFiftyRecord, Long> {

    @Query(
            "select r from OneToFiftyRecord r where r.createdAt >= :from"
                    + " order by r.timeMs asc, r.id asc")
    List<OneToFiftyRecord> findRanking(LocalDateTime from, Pageable pageable);

    @Query(
            "select count(r) from OneToFiftyRecord r where r.createdAt >= :from and r.timeMs < :timeMs")
    long countFaster(LocalDateTime from, int timeMs);

    @Transactional
    @Modifying
    @Query("delete from OneToFiftyRecord r where r.createdAt < :before")
    int deleteBefore(LocalDateTime before);
}
