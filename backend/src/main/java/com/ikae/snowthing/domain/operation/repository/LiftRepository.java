package com.ikae.snowthing.domain.operation.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ikae.snowthing.domain.operation.entity.Lift;

public interface LiftRepository extends JpaRepository<Lift, Long> {

    /** idx_lift_resort_order를 탄다. */
    @Query(
            "SELECT l FROM Lift l WHERE l.resort.id IN :resortIds"
                    + " ORDER BY l.resort.id, l.displayOrder, l.id")
    List<Lift> findAllByResortIds(@Param("resortIds") Collection<Long> resortIds);
}
