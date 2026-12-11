package com.ikae.snowthing.domain.push.service;

import java.time.LocalDateTime;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.push.repository.AppPushDeviceRepository;

import lombok.RequiredArgsConstructor;

/**
 * 기기 행 하나를 회원 행 잠금 아래에서 넣는다. 탈퇴({@code MemberWithdrawalService.withdraw})도 같은 회원 행을 잠그고 기기를 지우므로,
 * 탈퇴와 동시에 들어온 등록이 탈퇴 뒤에 기기를 남기지 못한다. 둘 다 회원 행을 먼저 잠가 순서가 같아 교착이 생기지 않는다.
 */
@Component
@RequiredArgsConstructor
class AppPushDeviceWriter {

    private final MemberRepository memberRepository;
    private final AppPushDeviceRepository deviceRepository;

    /** 회원이 없거나 탈퇴했으면 넣지 않고 false를 돌려준다. */
    @Transactional
    public boolean upsertForLiveMember(
            Long memberId, String token, String platform, String appVersion, LocalDateTime now) {
        boolean live =
                memberRepository
                        .findByIdForUpdate(memberId)
                        .filter(member -> member.getStatus() != MemberStatus.WITHDRAWN)
                        .isPresent();
        if (!live) {
            return false;
        }
        deviceRepository.upsert(memberId, token, platform, appVersion, now);
        return true;
    }
}
