package com.ikae.snowthing.domain.email.service;

import java.time.Clock;
import java.time.LocalDateTime;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.auth.service.LoginAttemptLimiter;
import com.ikae.snowthing.domain.email.entity.EmailVerification;
import com.ikae.snowthing.domain.email.entity.EmailVerificationPurpose;
import com.ikae.snowthing.domain.email.entity.EmailVerificationStatus;
import com.ikae.snowthing.domain.email.repository.EmailVerificationRepository;
import com.ikae.snowthing.domain.email.security.EmailVerificationHasher;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.token.MemberAuthRevoker;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private final EmailVerificationRepository verificationRepository;
    private final EmailVerificationHasher hasher;
    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final Clock clock;
    private final MemberAuthRevoker memberAuthRevoker;

    @Transactional
    public String reset(String rawToken, String newPassword) {
        String tokenDigest = hasher.digestToken(rawToken);
        EmailVerification verification =
                verificationRepository
                        .findByTokenDigestAndPurposeForUpdate(
                                tokenDigest, EmailVerificationPurpose.PASSWORD_RESET)
                        .orElseThrow(() -> new CustomException(ErrorCode.EMAIL_TOKEN_INVALID));
        LocalDateTime now = LocalDateTime.now(clock);
        if (verification.getStatus() != EmailVerificationStatus.VERIFIED
                || verification.getTokenExpiresAt() == null
                || !verification.getTokenExpiresAt().isAfter(now)) {
            throw new CustomException(ErrorCode.EMAIL_TOKEN_EXPIRED);
        }
        Member member =
                memberRepository
                        .findByEmail(verification.getEmail())
                        .orElseThrow(() -> new CustomException(ErrorCode.EMAIL_TOKEN_INVALID));
        member.changePassword(passwordEncoder.encode(newPassword));
        member.verifyEmail(now);
        verification.consume(now);
        // 메일함을 가진 본인이 확인됐으므로 남이 실패를 쌓아 걸어 둔 계정 로그인 잠금을 푼다.
        loginAttemptLimiter.clearAccount(member.getEmail());
        // IKA-136 모든 기기의 리프레시 토큰을 지운다. Redis가 실패하면 503으로 이 트랜잭션도 되돌린다.
        memberAuthRevoker.revokeAllOrThrow(member.getPublicId());
        return member.getPublicId();
    }
}
