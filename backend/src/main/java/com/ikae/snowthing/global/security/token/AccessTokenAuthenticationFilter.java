package com.ikae.snowthing.global.security.token;

import java.io.IOException;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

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
 * 액세스 토큰 쿠키로 인증한다(IKA-134). IKA-139부터 세션이 없어 사람 회원의 유일한 인증 수단이다.
 *
 * <ul>
 *   <li>이미 인증된 요청(봇 위임, API 토큰)은 그대로 둔다.
 *   <li>인증이 없고 액세스 쿠키가 있으면 검증한 뒤 공개 ID로 회원을 DB에서 읽어 {@link CustomUserDetails}를 만든다. 권한과 정지는 토큰이 아니라
 *       이 행을 따른다.
 *   <li>토큰이 틀렸거나(형식, 서명, 모르는 kid) 회원이 없거나 정지, 탈퇴, 비활성이면 토큰이 없는 요청처럼 넘긴다. 보호된 주소면 진입점이 401을 낸다. 서명은
 *       맞고 만료만 됐으면 진입점이 {@code TOKEN_EXPIRED} 코드를 고르도록 요청 속성에 표시하고, 공개 주소도 알 수 있게 응답 헤더 {@value
 *       #TOKEN_EXPIRED_HEADER}를 붙인다.
 * </ul>
 *
 * <p>토큰은 쿠키로만 받는다. Authorization 헤더는 봇 위임과 API 토큰 필터의 몫이라 Bearer 헤더가 있으면 이 필터는 쿠키를 읽지 않는다.
 */
@RequiredArgsConstructor
public class AccessTokenAuthenticationFilter extends OncePerRequestFilter {

    /** 서명은 맞지만 만료된 액세스 토큰만 있었다는 표시. 인증 진입점이 401 코드를 고를 때 읽는다. */
    public static final String TOKEN_EXPIRED_ATTRIBUTE =
            AccessTokenAuthenticationFilter.class.getName() + ".TOKEN_EXPIRED";

    /** 서명은 맞지만 만료된 액세스 토큰이 왔다는 응답 헤더(IKA-139). 응답 코드와 상관없이 붙는다. */
    public static final String TOKEN_EXPIRED_HEADER = "X-Snowthing-Token-Expired";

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
        if (!isAuthenticated(existing)) {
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
                // IKA-139 공개 API는 만료 토큰이어도 비회원으로 200을 준다. 세션이 없으니 프론트가 이 헤더를 보고 재발급한 뒤 다시 부른다.
                response.setHeader(TOKEN_EXPIRED_HEADER, "1");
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
