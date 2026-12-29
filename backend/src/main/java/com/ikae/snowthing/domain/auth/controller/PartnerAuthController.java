package com.ikae.snowthing.domain.auth.controller;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.ikae.snowthing.domain.auth.oauth2.OAuth2Properties;
import com.ikae.snowthing.domain.auth.partner.PartnerAuthService;
import com.ikae.snowthing.domain.auth.partner.PartnerRequestLimiter;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

/**
 * 다른 앱(파트너)용 눈팅 계정 연결 API. 흐름은 {@link PartnerAuthService}에 적었다.
 *
 * <ul>
 *   <li>{@code GET /authorize}: 시스템 브라우저가 연다. 로그인 없이 받는다.
 *   <li>{@code /requests/*}: 동의 화면이 부른다. 웹 로그인과 CSRF 토큰이 필요하다.
 *   <li>{@code POST /token}: 파트너 서버가 부른다. 쿠키로 인증하지 않고 몸통의 클라이언트 비밀값을 본다. CSRF를
 *       건너뛴다(SecurityConfig).
 *   <li>{@code /connections}: 마이페이지의 연결된 앱 목록과 연결 해제.
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/auth/partner")
@RequiredArgsConstructor
public class PartnerAuthController {

    static final String CONSENT_PATH = "/partner/authorize";

    private final PartnerAuthService partnerAuthService;
    private final PartnerRequestLimiter requestLimiter;
    private final ClientIpResolver clientIpResolver;
    private final OAuth2Properties oauth2Properties;

    /**
     * 클라이언트나 반환 주소가 틀리면 그 주소로 보내지 않고 눈팅 동의 화면에 오류를 보인다. 나머지 오류는 반환 주소에 OAuth 오류를 붙여 보내 시스템 브라우저가
     * 닫히게 한다.
     */
    @GetMapping("/authorize")
    public ResponseEntity<Void> authorize(
            @RequestParam(name = "client_id", required = false) String clientId,
            @RequestParam(name = "redirect_uri", required = false) String redirectUri,
            @RequestParam(name = "code_challenge", required = false) String codeChallenge,
            @RequestParam(name = "code_challenge_method", required = false)
                    String codeChallengeMethod,
            @RequestParam(required = false) String state,
            HttpServletRequest httpRequest) {
        try {
            partnerAuthService.requireClient(clientId, redirectUri);
        } catch (CustomException exception) {
            return redirect(consentPage("error", exception.getErrorCode().name()));
        }
        try {
            requestLimiter.checkBrowser(clientIpResolver.resolve(httpRequest), null);
            String requestId =
                    partnerAuthService.start(
                            clientId, redirectUri, codeChallenge, codeChallengeMethod, state);
            return redirect(consentPage("request", requestId));
        } catch (CustomException exception) {
            String error =
                    exception.getErrorCode() == ErrorCode.PARTNER_REQUEST_INVALID
                            ? "invalid_request"
                            : "temporarily_unavailable";
            return redirect(PartnerAuthService.errorRedirect(redirectUri, error, state));
        }
    }

    @GetMapping("/requests/{requestId}")
    public ResponseEntity<PartnerAuthService.ConsentScreen> describe(
            @PathVariable String requestId,
            @AuthenticationPrincipal CustomUserDetails user,
            HttpServletRequest httpRequest) {
        CustomUserDetails member = requireMember(user);
        requestLimiter.checkBrowser(clientIpResolver.resolve(httpRequest), member.getPublicId());
        return noStore(partnerAuthService.describe(requestId, member.getMember()));
    }

    @PostMapping("/requests/{requestId}/approve")
    public ResponseEntity<RedirectResponse> approve(
            @PathVariable String requestId,
            @RequestBody(required = false) ApproveRequest request,
            @AuthenticationPrincipal CustomUserDetails user,
            HttpServletRequest httpRequest) {
        CustomUserDetails member = requireMember(user);
        requestLimiter.checkBrowser(clientIpResolver.resolve(httpRequest), member.getPublicId());
        return noStore(
                new RedirectResponse(
                        partnerAuthService.approve(
                                requestId,
                                member.getMember(),
                                request == null ? null : request.scope())));
    }

    @PostMapping("/requests/{requestId}/deny")
    public ResponseEntity<RedirectResponse> deny(
            @PathVariable String requestId,
            @AuthenticationPrincipal CustomUserDetails user,
            HttpServletRequest httpRequest) {
        CustomUserDetails member = requireMember(user);
        requestLimiter.checkBrowser(clientIpResolver.resolve(httpRequest), member.getPublicId());
        return noStore(new RedirectResponse(partnerAuthService.deny(requestId)));
    }

    /** 파트너 서버끼리 부른다. 응답에 눈팅 토큰은 없다. */
    @PostMapping("/token")
    public ResponseEntity<PartnerAuthService.PartnerIdentity> token(
            @RequestBody TokenRequest request, HttpServletRequest httpRequest) {
        requestLimiter.checkTokenIp(clientIpResolver.resolve(httpRequest));
        return noStore(
                partnerAuthService.exchange(
                        request.clientId(),
                        request.clientSecret(),
                        request.code(),
                        request.codeVerifier()));
    }

    @GetMapping("/connections")
    public ResponseEntity<List<ConnectedAppResponse>> connections(
            @AuthenticationPrincipal CustomUserDetails user) {
        CustomUserDetails member = requireMember(user);
        return noStore(
                partnerAuthService.connectedApps(member.getMemberId()).stream()
                        .map(
                                app ->
                                        new ConnectedAppResponse(
                                                app.clientId(), app.name(), app.connectedAt()))
                        .toList());
    }

    @DeleteMapping("/connections/{clientId}")
    public ResponseEntity<Void> disconnect(
            @PathVariable String clientId,
            @AuthenticationPrincipal CustomUserDetails user,
            HttpServletRequest httpRequest) {
        CustomUserDetails member = requireMember(user);
        requestLimiter.checkBrowser(clientIpResolver.resolve(httpRequest), member.getPublicId());
        partnerAuthService.disconnect(member.getMemberId(), clientId);
        return ResponseEntity.noContent().build();
    }

    /** 봇 위임과 API 토큰 주체는 회원 본인의 로그인이 아니다. */
    private static CustomUserDetails requireMember(CustomUserDetails user) {
        if (user == null || user.getClass() != CustomUserDetails.class) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
        return user;
    }

    private String consentPage(String parameter, String value) {
        return UriComponentsBuilder.fromUriString(
                        oauth2Properties.effectiveFrontendBaseUrl() + CONSENT_PATH)
                .queryParam(parameter, value)
                .encode()
                .build()
                .toUriString();
    }

    private static ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .location(URI.create(location))
                .build();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record TokenRequest(
            @JsonProperty("client_id") String clientId,
            @JsonProperty("client_secret") String clientSecret,
            @JsonProperty("code") String code,
            @JsonProperty("code_verifier") String codeVerifier) {}

    public record RedirectResponse(String redirectUrl) {}

    /**
     * @param scope 동의 화면이 보여 준 항목. IKA-234 전 화면은 보내지 않는다
     */
    public record ApproveRequest(String scope) {}

    public record ConnectedAppResponse(String clientId, String name, LocalDateTime connectedAt) {}
}
