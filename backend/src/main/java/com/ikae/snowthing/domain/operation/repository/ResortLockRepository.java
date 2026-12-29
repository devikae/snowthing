package com.ikae.snowthing.domain.operation.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.ikae.snowthing.domain.member.entity.Resort;

/** 운행 상태 저장을 리조트 단위로 줄 세운다. 첫 줄을 두 관리자가 동시에 만들 때 UNIQUE 충돌로 500이 나지 않게 한다. */
public interface ResortLockRepository extends Repository<Resort, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Resort r WHERE r.code = :code")
    Optional<Resort> findByCodeForUpdate(@Param("code") String code);
}
