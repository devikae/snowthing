package com.ikae.snowthing.domain.firstcome.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ikae.snowthing.domain.firstcome.entity.FirstComeWinner;

public interface FirstComeWinnerRepository extends JpaRepository<FirstComeWinner, Long> {

    Optional<FirstComeWinner> findByEventIdAndMemberId(Long eventId, Long memberId);

    long countByEventId(Long eventId);

    List<FirstComeWinner> findAllByEventIdOrderByWinRankAscIdAsc(Long eventId);
}
