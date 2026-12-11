package com.ikae.snowthing.global.security.token;

import java.io.IOException;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.RecentAuthentication;

import lombok.RequiredArgsConstructor;

/**
 * 액세스 토큰 쿠키로 인증한다(IKA-134). 세션과 병행하는 기간(T3~T6)에 쓴다.
 *
 * <ul>
 *   <li>이미 인증된 요청(세션, 봇 위임, API 토큰)은 그대로 둔다. 세션 인증이 토큰보다 우선이다.
 *   <li>인증이 없고 액세스 쿠키가 있으면 검증한 뒤 공개 ID로 회원을 DB에서 읽어 {@link CustomUserDetails}를 만든다. 권한과 정지는 토큰이 아니라
 *       이 행을 따른다. 세션은 만들지 않는다.
 *   <li>토큰이 틀렸거나(형식, 서명, 모르는 kid) 회원이 없거나 정지, 탈퇴, 비활성이면 토큰이 없는 요청처럼 넘긴다. 보호된 주소면 기존 진입점이 401을 낸다.
 *       서명은 맞고 만료만 됐으면 진입점이 {@code TOKEN_EXPIRED} 코드를 고르도록 요청 속성에 표시한다.
 *   <li>세션으로만 인증된 일반 회원 요청에 그 회원의 액세스 쿠키가 없으면 새 토큰을 내려준다(강제 로그아웃 없는 전환). 쿠키는 만료돼도 서명이 맞으면 "이미 받음"으로
 *       보아 한 번만 내려준다. 봇 위임과 API 토큰 주체, Authorization 헤더가 있는 요청에는 내려주지 않는다.
 * </ul>
 *
 * <p>토큰은 쿠키로만 받는다. Authorization 헤더는 봇 위임과 API 토큰 필터의 몫이라 Bearer 헤더가 있으면 이 필터는 쿠키를 읽지 않는다.
 */
@RequiredArgsConstructor
public class AccessTokenAuthenticationFilter extends OncePerRequestFilter {

    /** 서명은 맞지만 만료된 액세스 토큰만 있었다는 표시. 인증 진입점이 401 코드를 고를 때 읽는다. */
    public static final String TOKEN_EXPIRED_ATTRIBUTE =
            AccessTokenAuthenticationFilter.class.getName() + ".TOKEN_EXPIRED";

    private static final String BEARER_PREFIX = "Bearer ";

    private final AccessTokenService accessTokenService;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final MemberRepository memberRepository;
    private final RequestAttributeSecurityContextRepository requestContextRepository =
            new RequestAttributeSecurityContextRepository();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!accessTokenService.isEnabled() || hasBearerHeader(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        Authentication existing = SecurityContextHolder.getContext().getAuthentication();
        if (isAuthenticated(existing)) {
            upgradeSessionIfNeeded(request, response, existing);
        } else {
            authenticateFromCookie(request, response);
        }
        filterChain.doFilter(request, response);
    }

    private void authenticateFromCookie(HttpServletRequest request, HttpServletResponse response) {
        String token = tokenCookieIssuer.readAccessCookie(request);
        if (token == null) {
            return;
        }
        Optional<AccessTokenClaims> claims = accessTokenService.verify(token);
        if (claims.isEmpty()) {
            if (accessTokenService.readIgnoringExpiry(token).isPresent()) {
                request.setAttribute(TOKEN_EXPIRED_ATTRIBUTE, Boolean.TRUE);
            }
            return;
        }
        Optional<Member> member = memberRepository.findByPublicId(claims.get().publicId());
        if (member.isEmpty()) {
            return;
        }
        CustomUserDetails userDetails = new CustomUserDetails(member.get());
        // 세션 로그인과 같은 규칙: 정지(SUSPENDED)와 탈퇴(WITHDRAWN) 같은 비활성 회원은 인증하지 않는다.
        if (!userDetails.isEnabled() || !userDetails.isAccountNonLocked()) {
            return;
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        userDetails, null, userDetails.getAuthorities()));
        SecurityContextHolder.setContext(context);
        // 요청 속성에만 저장한다. 세션 관리 필터가 이 저장을 보고 세션을 만들지 않는다(세션에는 저장하지 않음).
        requestContextRepository.saveContext(context, request, response);
        request.setAttribute(
                RecentAuthentication.TOKEN_AUTH_TIME_ATTRIBUTE, claims.get().authTime());
    }

    private void upgradeSessionIfNeeded(
            HttpServletRequest request, HttpServletResponse response, Authentication existing) {
        // 하위 클래스(봇 위임, API 토큰 주체)는 세션 사용자가 아니다.
        if (existing.getPrincipal() == null
                || existing.getPrincipal().getClass() != CustomUserDetails.class) {
            return;
        }
        HttpSession session = request.getSession(false);
        if (session == null || response.isCommitted()) {
            return;
        }
        CustomUserDetails user = (CustomUserDetails) existing.getPrincipal();
        String publicId = user.getPublicId();
        boolean alreadyIssued =
                accessTokenService
                        .readIgnoringExpiry(tokenCookieIssuer.readAccessCookie(request))
                        .filter(claims -> claims.publicId().equals(publicId))
                        .isPresent();
        if (alreadyIssued) {
            return;
        }
        tokenCookieIssuer.upgradeSession(
                request,
                response,
                publicId,
                user.getMember().getId(),
                user.getMember().getRole(),
                session);
    }

    private static boolean isAuthenticated(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static boolean hasBearerHeader(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        return authorization != null && authorization.startsWith(BEARER_PREFIX);
    }
}
