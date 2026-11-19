package com.ikae.snowthing.domain.avatar.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ikae.snowthing.domain.avatar.entity.MemberAvatar;

public interface MemberAvatarRepository extends JpaRepository<MemberAvatar, Long> {
    /** 정리 작업이 삭제 직전에 확인한다. 아이콘과 전신 키 인덱스를 각각 탄다. */
    @Query(
            "select count(a) > 0 from MemberAvatar a"
                    + " where a.iconImageKey = :key or a.fullImageKey = :key")
    boolean isImageKeyInUse(@Param("key") String key);
}
