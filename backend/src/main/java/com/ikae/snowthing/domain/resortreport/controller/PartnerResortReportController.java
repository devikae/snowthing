package com.ikae.snowthing.domain.resortreport.controller;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.auth.partner.PartnerAuthService;
import com.ikae.snowthing.domain.auth.partner.PartnerRequestLimiter;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.resortreport.dto.PartnerResortReportRequest;
import com.ikae.snowthing.domain.resortreport.dto.ResortReportCreateRequest;
import com.ikae.snowthing.domain.resortreport.entity.ResortReportSource;
import com.ikae.snowthing.domain.resortreport.service.ResortReportService;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.idempotency.IdempotencyTarget;
import com.ikae.snowthing.global.idempotency.IdempotentCreateHandler;
import com.ikae.snowthing.global.security.ContentWriteRateLimiter;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;

/**
 * 파트너 서버가 눈팅 계정을 연결한 회원 대신 설질 제보를 쓴다(IKA-234). 서버끼리만 부른다.
 *
 * <p>인증은 HTTP Basic(client_id:client_secret, RFC 6749의 client_secret_basic)이다. 쿠키를 보지 않고 만들지도 않아
 * CSRF 검사를 건너뛴다. 회원은 몸통의 가명 ID로 찾고, 연결 중이며 설질 제보 올리기에 동의한 활성 회원만 받는다. 쓰기 한도와 하루 5건 한도는 웹 제보와 같은 회원
 * 예산을 쓴다.
 */
@RestController
@RequestMapping("/api/v1/partner/resort-reports")
@RequiredArgsConstructor
public class PartnerResortReportController {

    private static final String BASIC = "Basic ";

    private final PartnerAuthService partnerAuthService;
    private final PartnerRequestLimiter requestLimiter;
    private final ResortReportService resortReportService;
    private final ContentWriteRateLimiter contentWriteRateLimiter;
    private final IdempotentCreateHandler idempotentCreateHandler;

    @PostMapping
    public ResponseEntity<Object> create(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                    String authorization,
            @RequestHeader(value = IdempotentCreateHandler.HEADER, required = false)
                    String idempotencyKey,
            @Valid @RequestBody PartnerResortReportRequest request) {
        String[] credentials = basicCredentials(authorization);
        String clientId = credentials[0];
        partnerAuthService.requireClientSecret(clientId, credentials[1]);
        boolean hasMember = !request.isGuest();
        boolean hasGuestKey = request.partnerUserKey() != null;
        if (hasMember == hasGuestKey) {
            throw new CustomException(ErrorCode.PARTNER_AUTHOR_INVALID);
        }
        if (!hasMember) {
            return createGuest(clientId, idempotencyKey, request);
        }
        requestLimiter.checkWrite(clientId, request.snowthingUserId());
        Member member =
                partnerAuthService.requireConnectedMember(
                        clientId,
                        request.snowthingUserId(),
                        PartnerAuthService.SCOPE_RESORT_REPORT);
        Long resortId = resortReportService.requireServiceResortId(request.resortCode());
        CustomUserDetails author = new CustomUserDetails(member);
        ResortReportCreateRequest create =
                ResortReportCreateRequest.builder()
                        .resortId(resortId)
                        .content(request.content())
                        .build();
        return idempotentCreateHandler.create(
                IdempotencyTarget.RESORT_REPORT,
                idempotencyKey,
                author,
                null,
                create,
                () ->
                        contentWriteRateLimiter.check(
                                author, null, ContentWriteRateLimiter.Action.RESORT_REPORT),
                () -> resortReportService.createReport(member.getId(), create));
    }

    /**
     * 눈팅 계정을 연결하지 않은 파트너 사용자의 제보(IKA-234 후속). 회원이 없으므로 쓰기 연타 한도 대신 파트너 한도(키별 분당 6회, 파트너 전체 분당
     * 120회)를 쓰고, 하루 5건은 서비스가 키로 센다. 재전송 처리는 (클라이언트, 키)를 작성자로 본다.
     */
    private ResponseEntity<Object> createGuest(
            String clientId, String idempotencyKey, PartnerResortReportRequest request) {
        ResortReportSource source = guestSource(clientId);
        String key = request.partnerUserKey();
        requestLimiter.checkWrite(clientId, "guest:" + key);
        Long resortId = resortReportService.requireServiceResortId(request.resortCode());
        ResortReportCreateRequest create =
                ResortReportCreateRequest.builder()
                        .resortId(resortId)
                        .content(request.content())
                        .build();
        return idempotentCreateHandler.create(
                IdempotencyTarget.RESORT_REPORT,
                idempotencyKey,
                null,
                "partner-guest:" + clientId + ":" + key,
                create,
                () -> {},
                () -> resortReportService.createPartnerGuestReport(source, key, create));
    }

    /** 미연결 사용자 제보를 받는 파트너와 그 출처. 지금은 파우더스만이다. */
    static ResortReportSource guestSource(String clientId) {
        if ("powders".equals(clientId)) {
            return ResortReportSource.POWDERS;
        }
        throw new CustomException(ErrorCode.PARTNER_GUEST_NOT_ALLOWED);
    }

    /** {@code Basic base64(client_id:client_secret)}. 형식이 틀리면 클라이언트 인증 실패와 같은 401이다. */
    static String[] basicCredentials(String authorization) {
        // 인증 스킴 이름은 대소문자를 구분하지 않는다(RFC 9110 11.1).
        if (authorization == null
                || !authorization.regionMatches(true, 0, BASIC, 0, BASIC.length())) {
            throw new CustomException(ErrorCode.PARTNER_CLIENT_INVALID);
        }
        String decoded;
        try {
            decoded =
                    new String(
                            Base64.getDecoder()
                                    .decode(authorization.substring(BASIC.length()).trim()),
                            StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.PARTNER_CLIENT_INVALID);
        }
        int colon = decoded.indexOf(':');
        if (colon <= 0) {
            throw new CustomException(ErrorCode.PARTNER_CLIENT_INVALID);
        }
        // client_secret_basic은 ID와 비밀값을 각각 폼 인코딩한 뒤 붙인다(RFC 6749 2.3.1).
        try {
            return new String[] {
                URLDecoder.decode(decoded.substring(0, colon), StandardCharsets.UTF_8),
                URLDecoder.decode(decoded.substring(colon + 1), StandardCharsets.UTF_8)
            };
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.PARTNER_CLIENT_INVALID);
        }
    }
}
