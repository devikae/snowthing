package com.ikae.snowthing.domain.practice.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ikae.snowthing.domain.practice.entity.PracticeProfile;

public interface PracticeProfileRepository extends JpaRepository<PracticeProfile, Long> {

    Optional<PracticeProfile> findByShareToken(String shareToken);

    @Query(
            "SELECT p FROM PracticeProfile p LEFT JOIN FETCH p.titleSkill"
                    + " WHERE p.memberId = :memberId")
    Optional<PracticeProfile> findWithTitle(@Param("memberId") Long memberId);
}
