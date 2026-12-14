package com.ikae.snowthing.domain.auth.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.auth.dto.MemberLoginResponse;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.service.EmailNormalizer;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.AccountSuspendedException;
import com.ikae.snowthing.global.exception.CustomAuthException;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private final MemberRepository memberRepository;
    private final EmailNormalizer emailNormalizer;

    /** 프로필 정보 및 선호 스키장/라이딩 성향 QueryDSL DTO 프로젝션 조회 (방어적 복사 적용) */
    public MemberLoginResponse getMemberProfileByEmail(String email) {
        return memberRepository
                .findProfileByEmail(emailNormalizer.normalize(email))
                .orElseThrow(() -> new CustomAuthException(ErrorCode.MEMBER_NOT_FOUND));
    }

    /**
     * 토큰을 발급한 뒤 상태를 다시 읽는다(IKA-139). 인증과 발급 사이에 정지가 끼어들면 정지 처리가 토큰을 지울 때 이 family가 아직 없어 살아남기 때문이다.
     * 정지는 커밋 뒤 토큰을 지우므로 발급 후 읽으면 둘 중 하나는 반드시 이 로그인을 잡는다. 액세스 토큰은 요청마다 회원 상태를 읽어 어차피 막히지만, 로그인 응답
     * 자체를 실패로 돌려주려고 둔다.
     */
    public void ensureStillActive(String publicId) {
        Member member =
                memberRepository
                        .findByPublicId(publicId)
                        .orElseThrow(() -> new CustomAuthException(ErrorCode.MEMBER_NOT_FOUND));
        MemberStatus status = member.getStatus();
        if (status == MemberStatus.SUSPENDED) {
            throw new AccountSuspendedException(member.getSuspendedUntil());
        }
        if (status == MemberStatus.WITHDRAWN) {
            throw new CustomException(ErrorCode.ACCOUNT_WITHDRAWN);
        }
    }
}
