package com.ikae.snowthing.domain.push.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.push.entity.AppPushDevice;

public interface AppPushDeviceRepository extends JpaRepository<AppPushDevice, Long> {

    /**
     * 토큰 유니크 키로 한 문장에 넣거나 고친다. 다른 계정이 같은 기기에서 등록하면 회원이 바뀐다. 공유 기기에서 이전 계정의 알림이 계속 오지 않게 하려는 것이다.
     *
     * <p>문장 하나로 끝나므로 자기 트랜잭션으로 바로 커밋한다. 같은 키를 동시에 넣어 InnoDB가 한쪽을 되돌리면 호출자가 다시 시도한다.
     */
    @Transactional
    @Modifying
    @Query(
            value =
                    "INSERT INTO app_push_device"
                            + " (member_id, token, platform, app_version, created_at, last_used_at)"
                            + " VALUES (:memberId, :token, :platform, :appVersion, :now, :now)"
                            + " ON DUPLICATE KEY UPDATE member_id = VALUES(member_id),"
                            + " platform = VALUES(platform), app_version = VALUES(app_version),"
                            + " last_used_at = VALUES(last_used_at)",
            nativeQuery = true)
    int upsert(
            @Param("memberId") Long memberId,
            @Param("token") String token,
            @Param("platform") String platform,
            @Param("appVersion") String appVersion,
            @Param("now") LocalDateTime now);

    /** 회원의 기기 중 최근 {@code keep}개만 남기고 지운다. MySQL은 같은 테이블을 바로 서브쿼리로 못 읽어 파생 테이블로 한 번 감싼다. */
    @Transactional
    @Modifying
    @Query(
            value =
                    "DELETE FROM app_push_device WHERE member_id = :memberId"
                            + " AND app_push_device_id NOT IN (SELECT id FROM ("
                            + " SELECT app_push_device_id AS id FROM app_push_device"
                            + " WHERE member_id = :memberId"
                            + " ORDER BY last_used_at DESC, app_push_device_id DESC"
                            + " LIMIT :keep) recent)",
            nativeQuery = true)
    int deleteOlderThanRecent(@Param("memberId") Long memberId, @Param("keep") int keep);

    @Transactional
    @Modifying
    @Query("DELETE FROM AppPushDevice d WHERE d.memberId = :memberId AND d.token = :token")
    int deleteByMemberAndToken(@Param("memberId") Long memberId, @Param("token") String token);

    List<AppPushDevice> findAllByMemberIdInOrderByIdAsc(Collection<Long> memberIds);

    /**
     * 그 시각 이후로 다시 등록되거나 발송되지 않은 토큰만 지운다. 늦게 온 receipt가 그사이 앱을 다시 설치해 같은 토큰으로 등록한 기기를 지우지 않게 한다(등록하면
     * last_used_at이 새 시각이 된다).
     */
    @Transactional
    @Modifying
    @Query("DELETE FROM AppPushDevice d WHERE d.token IN :tokens AND d.lastUsedAt <= :usedAt")
    int deleteByTokensNotUsedAfter(
            @Param("tokens") Collection<String> tokens, @Param("usedAt") LocalDateTime usedAt);

    @Transactional
    @Modifying
    @Query("UPDATE AppPushDevice d SET d.lastUsedAt = :now WHERE d.token IN :tokens")
    int touch(@Param("tokens") Collection<String> tokens, @Param("now") LocalDateTime now);
}
