package com.ikae.snowthing.domain.push.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.regex.Pattern;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.stereotype.Service;

import com.ikae.snowthing.domain.push.dto.AppPushDeviceRequest;
import com.ikae.snowthing.domain.push.repository.AppPushDeviceRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomAuthException;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.ApiTokenUserDetails;
import com.ikae.snowthing.global.security.BotDelegatedUserDetails;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 내 앱 기기의 Expo 푸시 토큰 등록과 삭제(IKA-149). 설계: docs/conception/044_app_push/01_design.md
 *
 * <p>웹 푸시 구독과 같이 로그인 회원만 쓴다. 위임 토큰과 API 토큰은 기기를 가진 사람이 아니라서 401로 막는다. 발송 플래그가 꺼져 있어도 등록은 받아 둔다. 켜는
 * 순간부터 이미 앱을 연 회원에게 바로 보낼 수 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppPushDeviceService {

    /** 회원 한 명이 둘 수 있는 기기 수. 넘으면 오래 안 쓴 기기부터 지운다. 가짜 토큰을 잔뜩 넣어 발송을 부풀리는 것도 막는다. */
    static final int MAX_DEVICES_PER_MEMBER = 10;

    /** Expo 푸시 토큰 모양. 예전 이름(ExponentPushToken)과 새 이름(ExpoPushToken)을 모두 받는다. */
    private static final Pattern EXPO_TOKEN =
            Pattern.compile("^Expo(nent)?PushToken\\[[A-Za-z0-9_-]{1,200}]$");

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int UPSERT_ATTEMPTS = 3;

    private final AppPushDeviceRepository deviceRepository;
    private final AppPushDeviceWriter writer;
    private final Clock clock;

    /** 같은 토큰을 다시 등록하면 플랫폼, 앱 버전, 최근 사용 시각을 고치고, 다른 계정이었다면 지금 회원으로 옮긴다. */
    public void register(CustomUserDetails userDetails, AppPushDeviceRequest request) {
        Long memberId = requireMemberId(userDetails);
        if (!isExpoToken(request.token())) {
            throw new CustomException(ErrorCode.PUSH_DEVICE_INVALID);
        }
        String appVersion =
                request.appVersion() == null || request.appVersion().isBlank()
                        ? null
                        : request.appVersion().strip();
        for (int attempt = 1; ; attempt++) {
            try {
                if (!writer.upsertForLiveMember(
                        memberId,
                        request.token(),
                        request.platform(),
                        appVersion,
                        LocalDateTime.now(clock.withZone(KST)))) {
                    throw new CustomAuthException(ErrorCode.NOTIFICATION_LOGIN_REQUIRED);
                }
                break;
            } catch (CannotAcquireLockException e) {
                if (attempt >= UPSERT_ATTEMPTS) {
                    throw e;
                }
            }
        }
        // 넣기와 따로 커밋한다. 정리가 실패하면 다음 등록 때까지 잠깐 11개일 수 있다(웹 푸시와 같은 선택).
        try {
            deviceRepository.deleteOlderThanRecent(memberId, MAX_DEVICES_PER_MEMBER);
        } catch (CannotAcquireLockException e) {
            log.info("앱 푸시 기기 개수 정리를 다음 등록으로 미룹니다 memberId={}", memberId);
        }
    }

    /** 내 기기만 지운다. 없거나 남의 기기면 아무것도 하지 않는다. 로그아웃 때 앱이 부른다. */
    public void unregister(CustomUserDetails userDetails, String token) {
        Long memberId = requireMemberId(userDetails);
        deviceRepository.deleteByMemberAndToken(memberId, token);
    }

    static boolean isExpoToken(String token) {
        return token != null && EXPO_TOKEN.matcher(token).matches();
    }

    private static Long requireMemberId(CustomUserDetails userDetails) {
        if (userDetails == null
                || userDetails instanceof BotDelegatedUserDetails
                || userDetails instanceof ApiTokenUserDetails
                || userDetails.getMember() == null
                || userDetails.getMember().getId() == null) {
            throw new CustomAuthException(ErrorCode.NOTIFICATION_LOGIN_REQUIRED);
        }
        return userDetails.getMember().getId();
    }
}
