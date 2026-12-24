package com.ikae.snowthing.domain.firstcome.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ikae.snowthing.domain.firstcome.entity.FirstComeEvent;

public interface FirstComeEventRepository extends JpaRepository<FirstComeEvent, Long> {}
