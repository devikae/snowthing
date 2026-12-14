package com.ikae.snowthing.domain.practice.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ikae.snowthing.domain.practice.entity.PracticeStamp;
import com.ikae.snowthing.domain.practice.model.PracticeDays;

public interface PracticeStampRepository extends JpaRepository<PracticeStamp, Long> {

    /**
     * 같은 날 도장이 이미 있으면 아무것도 바꾸지 않는다. 연타와 동시 요청을 유니크 제약 하나로 받으면서 오류 없이 끝내려고 네이티브 문장을 쓴다. JPA save는
     * 중복에서 예외가 나 트랜잭션이 롤백 전용이 된다.
     */
    @Modifying
    @Query(
            value =
                    "INSERT INTO practice_stamp (member_id, practice_skill_id, practiced_on, created_at)"
                            + " VALUES (:memberId, :skillId, :practicedOn, :createdAt)"
                            + " ON DUPLICATE KEY UPDATE practice_stamp_id = practice_stamp_id",
            nativeQuery = true)
    int insertIgnoringDuplicate(
            @Param("memberId") Long memberId,
            @Param("skillId") Long skillId,
            @Param("practicedOn") LocalDate practicedOn,
            @Param("createdAt") LocalDateTime createdAt);

    @Modifying
    @Query(
            "DELETE FROM PracticeStamp s WHERE s.member.id = :memberId AND s.skill.id = :skillId"
                    + " AND s.practicedOn = :practicedOn")
    int deleteStamp(
            @Param("memberId") Long memberId,
            @Param("skillId") Long skillId,
            @Param("practicedOn") LocalDate practicedOn);

    @Query(
            "SELECT new com.ikae.snowthing.domain.practice.model.PracticeDays(s.skill.id, COUNT(s))"
                    + " FROM PracticeStamp s WHERE s.member.id = :memberId GROUP BY s.skill.id")
    List<PracticeDays> countDaysBySkill(@Param("memberId") Long memberId);

    /** 연습한 서로 다른 날 수. 하루에 여러 기술을 찍어도 하루다. 닫히거나 지운 기술의 도장은 화면에 없으므로 세지 않는다. */
    @Query(
            "SELECT COUNT(DISTINCT s.practicedOn) FROM PracticeStamp s WHERE s.member.id = :memberId"
                    + " AND s.skill.status = com.ikae.snowthing.domain.practice.entity.PracticeSkillStatus.OPEN"
                    + " AND s.skill.deletedAt IS NULL")
    long countPracticedDays(@Param("memberId") Long memberId);

    @Query(
            "SELECT COUNT(s) FROM PracticeStamp s WHERE s.member.id = :memberId"
                    + " AND s.skill.id = :skillId")
    long countDays(@Param("memberId") Long memberId, @Param("skillId") Long skillId);

    @Query(
            "SELECT s FROM PracticeStamp s JOIN FETCH s.skill WHERE s.member.id = :memberId"
                    + " AND s.practicedOn >= :from ORDER BY s.practicedOn DESC, s.id DESC")
    List<PracticeStamp> findRecent(@Param("memberId") Long memberId, @Param("from") LocalDate from);
}
