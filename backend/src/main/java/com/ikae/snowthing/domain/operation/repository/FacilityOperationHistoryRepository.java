package com.ikae.snowthing.domain.operation.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ikae.snowthing.domain.operation.entity.FacilityOperationHistory;

public interface FacilityOperationHistoryRepository
        extends JpaRepository<FacilityOperationHistory, Long> {}
