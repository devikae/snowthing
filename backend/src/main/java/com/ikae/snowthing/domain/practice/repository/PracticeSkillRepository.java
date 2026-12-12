package com.ikae.snowthing.domain.practice.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ikae.snowthing.domain.practice.entity.PracticeSkill;

public interface PracticeSkillRepository extends JpaRepository<PracticeSkill, Long> {

    /** 100줄 안쪽 표라 전부 읽고 열림 여부와 갈래는 서비스에서 거른다. 순서가 같으면 ID 순이다. */
    List<PracticeSkill> findAllByOrderBySportAscCategoryAscSortOrderAscIdAsc();

    Optional<PracticeSkill> findByCode(String code);
}
