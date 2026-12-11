package com.ikae.snowthing.domain.auth.controller;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ikae.snowthing.domain.auth.app.AppAuthProperties;
import com.ikae.snowthing.domain.auth.app.AppTokenService;
import com.ikae.snowthing.domain.auth.app.Pkce;
import com.ikae.snowthing.domain.auth.apple.AppleClient;
import com.ikae.snowthing.domain.auth.oauth2.OAuth2Properties;
import com.ikae.snowthing.domain.auth.oauth2.OAuthUserProfile;
import com.ikae.snowthing.domain.auth.oauth2.PendingSocialSignUpStore;
import com.ikae.snowthing.domain.auth.service.AuthService;
import com.ikae.snowthing.domain.auth.service.OAuthAuthorizationIpRateLimiter;
import com.ikae.snowthing.domain.auth.service.SocialAuthService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

/**
 * iOS 네이티브 Apple 로그인(IKA-150, expo-apple-authentication). 앱이 받은 identity token을 서버가 검증하고 앱 토큰을 준다.
 *
 * <ul>
 *   <li>기존 회원: 바로 앱 토큰({@code /api/v1/auth/app/exchange}와 같은 모양).
 *   <li>처음 온 사용자: 동의를 받아야 하므로 가입 대기 정보를 Redis에 두고 {@code signupPath}를 준다. 앱은 API 주소 뒤에 붙여 시스템 브라우저로 열고,
 *       동의를 마치면 소셜 로그인과 같이 {@code snowthing://auth/callback?code=}로 돌아와 PKCE로 교환한다.
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AppleNativeController {

    static final String NATIVE_SIGNUP_PATH = "/api/v1/auth/oauth2/apple/native-signup";

    private final AppleClient appleClient;
    private final AppTokenService appTokenService;
    private final SocialAuthService socialAuthService;
    private final AuthService authService;
    private final PendingSocialSignUpStore pendingSignUpStore;
    private final AppAuthProperties appAuthProperties;
    private final OAuth2Properties oauth2Properties;
    private final OAuthAuthorizationIpRateLimiter authorizationIpRateLimiter;
    private final ClientIpResolver clientIpResolver;
    private final Clock clock;

    @PostMapping("/apple/native")
    public ResponseEntity<AppleNativeResponse> nativeLogin(
            @RequestBody AppleNativeRequest request, HttpServletRequest httpRequest) {
        if (!appTokenService.isAvailable()) {
            throw new CustomException(ErrorCode.APP_LOGIN_UNAVAILABLE);
        }
        if (!appleClient.isNativeConfigured()) {
            throw new CustomException(ErrorCode.OAUTH_PROVIDER_NOT_CONFIGURED);
        }
        authorizationIpRateLimiter.check(clientIpResolver.resolve(httpRequest));
        OAuthUserProfile profile =
                appleClient.verifyNative(
                        request.identityToken(),
                        request.nonce(),
                        request.authorizationCode(),
                        request.fullName());
        Optional<Member> member = socialAuthService.findMemberForLogin(profile);
        if (member.isEmpty()) {
            if (!Pkce.isValidChallenge(request.codeChallenge())) {
                throw new CustomException(ErrorCode.APP_PKCE_REQUIRED);
            }
            String appRedirectUri =
                    appAuthProperties
                            .resolveRedirectUri(null)
                            .orElseThrow(
                                    () -> new CustomException(ErrorCode.APP_REDIRECT_NOT_ALLOWED));
            String id =
                    pendingSignUpStore.saveDetached(
                            profile, "/", appRedirectUri, request.codeChallenge());
            return noStore(AppleNativeResponse.signup(NATIVE_SIGNUP_PATH + "?ticket=" + id));
        }
        authService.ensureStillActive(member.get().getPublicId());
        socialAuthService.rememberProviderToken(profile);
        return noStore(
                AppleNativeResponse.tokens(
                        appTokenService.issueTokens(member.get(), Instant.now(clock))));
    }

    /** 앱이 시스템 브라우저로 여는 주소. 가입 대기 쿠키를 내리고 동의 화면으로 보낸다. */
    @GetMapping("/oauth2/apple/native-signup")
    public ResponseEntity<Void> nativeSignup(
            @RequestParam(required = false) String ticket, HttpServletResponse httpResponse) {
        String frontend = oauth2Properties.effectiveFrontendBaseUrl();
        String location =
                pendingSignUpStore.attach(httpResponse, ticket)
                        ? frontend + "/signup/social"
                        : frontend + "/login?error=" + ErrorCode.OAUTH_SIGNUP_EXPIRED.name();
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .location(URI.create(location))
                .build();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    /**
     * @param nonce 원본 nonce. 앱은 이 값의 SHA-256 hex를 Apple에 넘긴다
     * @param authorizationCode 탈퇴 때 철회할 Apple 리프레시 토큰을 받는 데 쓴다. 없으면 null
     * @param fullName 처음 로그인 때만 온다. 성과 이름을 붙인 한 문자열. 없으면 null
     * @param codeChallenge 처음 온 사용자가 가입 뒤 교환할 PKCE S256 challenge
     */
    public record AppleNativeRequest(
            String identityToken,
            String nonce,
            String authorizationCode,
            String fullName,
            String codeChallenge) {}

    public record AppleNativeResponse(
            boolean signupRequired,
            String signupPath,
            String accessToken,
            Long accessTokenExpiresIn,
            String refreshToken,
            Long refreshTokenExpiresIn) {

        static AppleNativeResponse signup(String path) {
            return new AppleNativeResponse(true, path, null, null, null, null);
        }

        static AppleNativeResponse tokens(AppTokenService.AppTokens tokens) {
            return new AppleNativeResponse(
                    false,
                    null,
                    tokens.accessToken(),
                    tokens.accessTtl().toSeconds(),
                    tokens.refreshToken(),
                    tokens.refreshTtl().toSeconds());
        }
    }
}
