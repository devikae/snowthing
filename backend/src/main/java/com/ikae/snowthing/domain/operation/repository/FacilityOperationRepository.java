package com.ikae.snowthing.domain.operation.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ikae.snowthing.domain.operation.entity.FacilityOperation;

public interface FacilityOperationRepository extends JpaRepository<FacilityOperation, Long> {

    List<FacilityOperation> findAllByResortIdIn(Collection<Long> resortIds);
}
