package com.ikae.snowthing.global.security.token;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.error.ErrorResponse;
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
 *       #TOKEN_EXPIRED_HEADER}를 붙인다. 쓰기는 401로 끊고 조회는 캐시하지 않게 한다(handleExpired 참고).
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
    private static final String NO_STORE = "no-store";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final AccessTokenService accessTokenService;
    private final TokenCookieIssuer tokenCookieIssuer;
    private final MemberRepository memberRepository;
    private final RequestAttributeSecurityContextRepository requestContextRepository =
            new RequestAttributeSecurityContextRepository();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (hasBearerHeader(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        Authentication existing = SecurityContextHolder.getContext().getAuthentication();
        if (isAuthenticated(existing)) {
            filterChain.doFilter(request, response);
            return;
        }
        String token = tokenCookieIssuer.readAccessCookie(request);
        if (token != null) {
            Optional<AccessTokenClaims> claims = accessTokenService.verify(token);
            if (claims.isPresent()) {
                authenticate(request, response, claims.get());
            } else if (accessTokenService.readIgnoringExpiry(token).isPresent()) {
                handleExpired(request, response, filterChain);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    /**
     * 서명은 맞고 만료만 된 토큰(IKA-139).
     *
     * <ul>
     *   <li>쓰기(비안전 메서드)는 여기서 401 {@code TOKEN_EXPIRED}로 끊는다. 공개 쓰기(비회원 신고, 캐릭터 테스트 결과 등)가 비회원으로 성공해
     *       계정과 이어지지 않는 일을 막는다. 프론트는 이 코드로 재발급한 뒤 한 번 다시 보낸다. CSRF 필터가 이 필터보다 앞이라 CSRF 없는 쓰기는 지금처럼
     *       403이다. 로그인, 재발급, 로그아웃 같은 인증 주소는 만료 토큰이 실려 와도 그대로 통과시킨다.
     *   <li>조회는 비회원으로 그대로 처리하고 응답에 만료 표시 헤더를 붙인다. 공개 API가 {@code Cache-Control: public}을 붙여도 이 응답은
     *       브라우저와 중간 캐시에 남지 않게 {@code no-store}로 고정한다. 캐시되면 재발급 뒤 다시 불러도 같은 비회원 응답과 헤더가 나와 재발급이
     *       되풀이된다.
     * </ul>
     */
    private void handleExpired(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws IOException, ServletException {
        request.setAttribute(TOKEN_EXPIRED_ATTRIBUTE, Boolean.TRUE);
        response.setHeader(TOKEN_EXPIRED_HEADER, "1");
        response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        if (isUnsafe(request) && !isAuthEndpoint(request)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(
                    response.getWriter(), ErrorResponse.from(ErrorCode.TOKEN_EXPIRED));
            return;
        }
        filterChain.doFilter(request, new NoStoreResponse(response));
    }

    private void authenticate(
            HttpServletRequest request, HttpServletResponse response, AccessTokenClaims claims) {
        Optional<Member> member = memberRepository.findByPublicId(claims.publicId());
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
        request.setAttribute(RecentAuthentication.TOKEN_AUTH_TIME_ATTRIBUTE, claims.authTime());
    }

    private static boolean isAuthenticated(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static boolean isUnsafe(HttpServletRequest request) {
        return !SAFE_METHODS.contains(request.getMethod().toUpperCase(Locale.ROOT));
    }

    private static boolean isAuthEndpoint(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/api/v1/auth/") || path.startsWith("/api/auth/");
    }

    /** 컨트롤러가 나중에 붙이는 Cache-Control을 무시해 만료 표시 응답을 캐시하지 않게 고정한다. */
    private static final class NoStoreResponse extends HttpServletResponseWrapper {

        NoStoreResponse(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void setHeader(String name, String value) {
            if (!isCacheHeader(name)) {
                super.setHeader(name, value);
            }
        }

        @Override
        public void addHeader(String name, String value) {
            if (!isCacheHeader(name)) {
                super.addHeader(name, value);
            }
        }

        @Override
        public void setDateHeader(String name, long date) {
            if (!isCacheHeader(name)) {
                super.setDateHeader(name, date);
            }
        }

        @Override
        public void addDateHeader(String name, long date) {
            if (!isCacheHeader(name)) {
                super.addDateHeader(name, date);
            }
        }

        private static boolean isCacheHeader(String name) {
            return HttpHeaders.CACHE_CONTROL.equalsIgnoreCase(name)
                    || HttpHeaders.EXPIRES.equalsIgnoreCase(name)
                    || HttpHeaders.ETAG.equalsIgnoreCase(name)
                    || HttpHeaders.LAST_MODIFIED.equalsIgnoreCase(name);
        }
    }

    private static boolean hasBearerHeader(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        return authorization != null && authorization.startsWith(BEARER_PREFIX);
    }
}
