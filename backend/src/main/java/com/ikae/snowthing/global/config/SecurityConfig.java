package com.ikae.snowthing.global.config;

import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ikae.snowthing.domain.apitoken.entity.ApiTokenScope;
import com.ikae.snowthing.domain.apitoken.service.ApiTokenService;
import com.ikae.snowthing.domain.auth.service.AuthService;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.config.websocket.ChatConnectionRegistry;
import com.ikae.snowthing.global.config.websocket.ChatSessionRevocationRegistry;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.error.ErrorResponse;
import com.ikae.snowthing.global.security.ApiTokenAuthenticationFilter;
import com.ikae.snowthing.global.security.BotDelegationAuthenticationFilter;
import com.ikae.snowthing.global.security.BotDelegationTokenService;
import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.MemberSessionRegistry;
import com.ikae.snowthing.global.security.PasswordLoginStatusChecks;
import com.ikae.snowthing.global.security.RememberMeSessionRegistrationFilter;
import com.ikae.snowthing.global.security.SnowthingRememberMeServices;
import com.ikae.snowthing.global.security.token.AccessTokenAuthenticationFilter;
import com.ikae.snowthing.global.security.token.AccessTokenService;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;

import lombok.RequiredArgsConstructor;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private static final String JSON_CONTENT_TYPE = "application/json;charset=UTF-8";
    private static final String LOGOUT_SUCCESS_MESSAGE = "LOGOUT_SUCCESS";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ChatSessionRevocationRegistry chatSessionRevocationRegistry;
    private final ChatConnectionRegistry chatConnectionRegistry;
    private final MemberSessionRegistry memberSessionRegistry;

    // 운영 프로필은 localhost를 빼고 https 출처만 둔다.
    @Value(
            "${snowthing.web.allowed-origins:http://localhost:3000,https://snowthing.org,https://www.snowthing.org}")
    private List<String> allowedOrigins;

    // 운영은 https로만 열리므로 CSRF 쿠키에 Secure를 붙인다.
    @Value("${snowthing.web.secure-cookies:false}")
    private boolean secureCookies;

    @Bean
    public ObjectMapper objectMapper() {
        return this.objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 이메일 로그인 인증 (IKA-115). 기본 설정과 같되 정지 확인을 비밀번호 검사 뒤로 옮긴다. 이유는 {@link PasswordLoginStatusChecks}
     * 참고. 이 빈이 하나뿐이라 전역 인증 관리자가 이것을 쓴다.
     */
    @Bean
    public DaoAuthenticationProvider daoAuthenticationProvider(
            UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setPreAuthenticationChecks(PasswordLoginStatusChecks::beforePassword);
        provider.setPostAuthenticationChecks(PasswordLoginStatusChecks::afterPassword);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private CookieCsrfTokenRepository csrfTokenRepository() {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.secure(secureCookies));
        return repository;
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        // 세션 저장소를 먼저 보고, 없으면 요청 속성을 본다(Spring Security 기본 구성과 같은 순서).
        // IKA-134 액세스 토큰 필터는 인증을 요청 속성에만 저장한다. 그래야 세션 관리 필터가 "이미 저장된 인증"으로 보고
        // 세션을 만들지 않는다. 로그인 컨트롤러의 저장은 지금처럼 세션에 들어간다.
        return new DelegatingSecurityContextRepository(
                new HttpSessionSecurityContextRepository(),
                new RequestAttributeSecurityContextRepository());
    }

    @Bean
    public BotDelegationAuthenticationFilter botDelegationAuthenticationFilter(
            BotDelegationTokenService tokenService, MemberRepository memberRepository) {
        return new BotDelegationAuthenticationFilter(tokenService, memberRepository, objectMapper);
    }

    @Bean
    public ApiTokenAuthenticationFilter apiTokenAuthenticationFilter(
            ApiTokenService apiTokenService) {
        return new ApiTokenAuthenticationFilter(apiTokenService, objectMapper);
    }

    /** 보안 필터 체인 안에서만 돌게 하고 서블릿 컨테이너에는 따로 등록하지 않는다. */
    @Bean
    public FilterRegistrationBean<ApiTokenAuthenticationFilter> apiTokenFilterRegistration(
            ApiTokenAuthenticationFilter filter) {
        FilterRegistrationBean<ApiTokenAuthenticationFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain filterChain(
            HttpSecurity http,
            BotDelegationAuthenticationFilter botDelegationAuthenticationFilter,
            ApiTokenAuthenticationFilter apiTokenAuthenticationFilter,
            SnowthingRememberMeServices rememberMeServices,
            AuthService authService,
            AccessTokenService accessTokenService,
            TokenCookieIssuer tokenCookieIssuer,
            MemberRepository memberRepository)
            throws Exception {
        http.addFilterBefore(
                        apiTokenAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(
                        botDelegationAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class)
                // IKA-134 액세스 토큰 쿠키 인증. Authorization 헤더를 쓰는 두 필터 뒤, 로그인 유지 쿠키 필터 앞에 둔다.
                // 토큰으로 인증되면 로그인 유지 필터가 건너뛰어 세션을 만들지 않는다. 플래그가 꺼져 있으면 그냥 넘긴다.
                .addFilterAfter(
                        new AccessTokenAuthenticationFilter(
                                accessTokenService, tokenCookieIssuer, memberRepository),
                        BotDelegationAuthenticationFilter.class)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(
                        csrf ->
                                csrf.csrfTokenRepository(csrfTokenRepository())
                                        .ignoringRequestMatchers("/ws-chat/**")
                                        // IKA-148 앱 로그인 API는 쿠키로 인증하지 않고 몸통의 코드와 토큰만 본다.
                                        // 응답도 쿠키를 만들지 않아 다른 사이트가 보내도 얻는 것이 없다.
                                        // 쿠키를 만드는 웹뷰 로그인은 Bearer 헤더가 있어야 해 CORS 사전 요청에 막힌다.
                                        // 웹 쿠키로 인증하는 /code는 CSRF를 그대로 검사한다.
                                        .ignoringRequestMatchers(
                                                "/api/v1/auth/app/exchange",
                                                "/api/v1/auth/app/refresh",
                                                "/api/v1/auth/app/logout",
                                                "/api/v1/auth/app/web-session",
                                                // IKA-150 몸통의 identity token만 본다. 쿠키를 만들지 않는다.
                                                "/api/v1/auth/apple/native",
                                                // 파트너 서버끼리 코드 교환. 몸통의 클라이언트 비밀값만 보고 쿠키를 만들지 않는다.
                                                "/api/v1/auth/partner/token",
                                                // IKA-234 파트너 서버가 회원 대신 쓰는 설질 제보. Basic 헤더의 클라이언트
                                                // 비밀값만 보고 쿠키로 인증하지 않는다.
                                                "/api/v1/partner/resort-reports")
                                        // IKA-150 Apple form_post 콜백은 다른 사이트 POST다. 상태를 바꾸지 않고 GET
                                        // 콜백으로 넘기기만 한다.
                                        .ignoringRequestMatchers(
                                                request ->
                                                        HttpMethod.POST.matches(request.getMethod())
                                                                && "/api/v1/auth/oauth2/callback/apple"
                                                                        .equals(
                                                                                request
                                                                                        .getRequestURI()))
                                        // API 토큰은 쿠키가 아니라 Authorization 헤더로만 온다. 토큰이 틀리면
                                        // ApiTokenAuthenticationFilter가 401로 끝내므로 세션으로 넘어가지 않는다.
                                        // 토큰 허용 경로만 CSRF를 건너뛴다. 로그아웃처럼 토큰 필터보다 앞에서 도는
                                        // 세션 처리에 가짜 Bearer 헤더로 CSRF 없이 들어오지 못하게 한다.
                                        .ignoringRequestMatchers(
                                                request ->
                                                        ApiTokenAuthenticationFilter
                                                                        .isApiTokenRequest(request)
                                                                && ApiTokenAuthenticationFilter
                                                                        .isAllowed(request)))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                // 세션이 없고 로그인 유지 쿠키만 있으면 쿠키로 다시 인증해 새 세션을 만든다.
                // 로그아웃 처리기도 함께 붙어 이 기기의 토큰을 지우고 쿠키를 없앤다.
                .rememberMe(
                        rememberMe ->
                                rememberMe
                                        .rememberMeServices(rememberMeServices)
                                        .key(rememberMeServices.getKey()))
                .addFilterAfter(
                        new RememberMeSessionRegistrationFilter(memberSessionRegistry, authService),
                        RememberMeAuthenticationFilter.class)
                .securityContext(
                        securityContext ->
                                securityContext.securityContextRepository(
                                        securityContextRepository()))
                .sessionManagement(
                        session ->
                                session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                                        .sessionFixation(
                                                sessionFixation ->
                                                        sessionFixation.changeSessionId()))
                .logout(
                        logout ->
                                logout.logoutUrl("/api/v1/auth/logout")
                                        .invalidateHttpSession(false)
                                        .clearAuthentication(true)
                                        .deleteCookies("JSESSIONID")
                                        // IKA-138 토큰으로 붙은 채팅 연결을 sid로 끊고, 끊기 전에 온 메시지도 거절하게 표시한다.
                                        .addLogoutHandler(
                                                (request, response, authentication) ->
                                                        tokenCookieIssuer
                                                                .readSessionId(request)
                                                                .ifPresent(
                                                                        sid -> {
                                                                            chatConnectionRegistry
                                                                                    .disconnectTokenSession(
                                                                                            sid);
                                                                            chatSessionRevocationRegistry
                                                                                    .revoke(sid);
                                                                        }))
                                        // 세션을 무효화하기 전에 돌아야 세션에 남은 리프레시 family를 읽는다.
                                        .addLogoutHandler(
                                                (request, response, authentication) ->
                                                        tokenCookieIssuer.logout(request, response))
                                        .addLogoutHandler(
                                                (request, response, authentication) -> {
                                                    HttpSession session = request.getSession(false);
                                                    if (session != null) {
                                                        if (authentication != null
                                                                && authentication.getPrincipal()
                                                                        instanceof
                                                                        CustomUserDetails
                                                                                        userDetails) {
                                                            memberSessionRegistry.unregister(
                                                                    userDetails.getPublicId(),
                                                                    session);
                                                        }
                                                        chatConnectionRegistry
                                                                .disconnectHttpSession(
                                                                        session.getId());
                                                        chatSessionRevocationRegistry.revoke(
                                                                session.getId());
                                                        session.invalidate();
                                                    }
                                                })
                                        .logoutSuccessHandler(
                                                (request, response, authentication) -> {
                                                    response.setStatus(HttpServletResponse.SC_OK);
                                                    response.setContentType(JSON_CONTENT_TYPE);
                                                    objectMapper.writeValue(
                                                            response.getWriter(),
                                                            Map.of(
                                                                    "message",
                                                                    LOGOUT_SUCCESS_MESSAGE));
                                                }))
                .exceptionHandling(
                        ex ->
                                ex.authenticationEntryPoint(
                                                (request, response, authException) -> {
                                                    response.setStatus(
                                                            HttpServletResponse.SC_UNAUTHORIZED);
                                                    response.setContentType(JSON_CONTENT_TYPE);
                                                    // IKA-134 서명은 맞고 만료만 된 액세스 토큰이면 코드를 나눈다.
                                                    // 프론트는 이 코드일 때만 재발급을 시도한다(T5).
                                                    ErrorCode code =
                                                            Boolean.TRUE.equals(
                                                                            request.getAttribute(
                                                                                    AccessTokenAuthenticationFilter
                                                                                            .TOKEN_EXPIRED_ATTRIBUTE))
                                                                    ? ErrorCode.TOKEN_EXPIRED
                                                                    : ErrorCode.LOGIN_REQUIRED;
                                                    objectMapper.writeValue(
                                                            response.getWriter(),
                                                            ErrorResponse.from(code));
                                                })
                                        .accessDeniedHandler(
                                                (request, response, accessDeniedException) -> {
                                                    response.setStatus(
                                                            HttpServletResponse.SC_FORBIDDEN);
                                                    response.setContentType(JSON_CONTENT_TYPE);
                                                    objectMapper.writeValue(
                                                            response.getWriter(),
                                                            ErrorResponse.from(
                                                                    ErrorCode.ACCESS_DENIED));
                                                }))
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(
                                                HttpMethod.GET,
                                                "/api/v1/market-listings/preview",
                                                "/api/v1/market-listings/*/share-preview",
                                                // 비회원 열람은 관리자 설정으로 컨트롤러에서 다시 확인한다.
                                                "/api/v1/market-listings",
                                                "/api/v1/market-listings/*",
                                                "/api/v1/market/categories",
                                                "/api/v1/carpools/**",
                                                "/api/carpools/**",
                                                "/api/v1/resort-reports/**")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/api/v1/carpools/auto-preview",
                                                "/api/carpools/auto-preview")
                                        .permitAll()
                                        // 비회원 신고. IP 기준 횟수 제한과 중복 차단은 컨트롤러와 서비스에서 한다.
                                        .requestMatchers(HttpMethod.POST, "/api/v1/reports")
                                        .permitAll()
                                        // IKA-27 비회원 캐릭터 테스트. 메서드와 경로를 정확히 적고 CSRF 검사는 그대로 받는다.
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/api/v1/character-test/result",
                                                "/api/v1/character-groups",
                                                "/api/v1/character-groups/*/participants")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/v1/character-groups/*",
                                                "/api/v1/character-groups/*/map")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.DELETE,
                                                "/api/v1/character-participants/me")
                                        .permitAll()
                                        // IKA-64 공유를 켠 시즌 결산만 공개한다. 내 기록 API는 아래 인증 규칙을 따른다.
                                        .requestMatchers(HttpMethod.GET, "/api/v1/season-shares/*")
                                        .permitAll()
                                        // IKA-231 선착순 이벤트의 남은 자리는 공개한다. 신청과 내 결과는 아래 인증 규칙을 따른다.
                                        .requestMatchers(
                                                HttpMethod.GET, "/api/v1/first-come-events/*")
                                        .permitAll()
                                        // IKA-98 슬로프 제원 비교는 읽기 전용 공개 API다.
                                        .requestMatchers(HttpMethod.GET, "/api/v1/slopes/**")
                                        .permitAll()
                                        // IKA-148 웹뷰에서 로그인한 회원만 앱 교환 코드를 받는다. 아래 app 전체 허용보다 먼저 둔다.
                                        .requestMatchers("/api/v1/auth/app/code")
                                        .authenticated()
                                        // 파트너 계정 연결의 시작(시스템 브라우저)과 서버끼리 교환만 로그인 없이 받는다.
                                        // 동의 화면과 연결된 앱 목록은 아래 기본 규칙(인증 필요)을 따른다.
                                        .requestMatchers(
                                                HttpMethod.GET, "/api/v1/auth/partner/authorize")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.POST, "/api/v1/auth/partner/token")
                                        .permitAll()
                                        // IKA-234 컨트롤러가 클라이언트 비밀값과 연결 회원을 확인한다.
                                        .requestMatchers(
                                                HttpMethod.POST, "/api/v1/partner/resort-reports")
                                        .permitAll()
                                        // 소셜 계정 연결은 로그인한 회원만 시작한다. 아래 oauth2 전체 허용보다 먼저 둔다.
                                        .requestMatchers("/api/v1/auth/oauth2/link/**")
                                        .authenticated()
                                        .requestMatchers(
                                                "/api/members",
                                                "/api/v1/members",
                                                "/api/auth/login",
                                                "/api/v1/auth/login",
                                                "/api/v1/auth/refresh",
                                                "/api/v1/auth/oauth2/**",
                                                "/api/v1/auth/app/**",
                                                "/api/v1/auth/apple/native",
                                                "/api/v1/auth/providers",
                                                "/api/v1/auth/email-verifications/**",
                                                "/api/v1/auth/password-reset",
                                                "/api/v1/auth/password-reset/**",
                                                "/api/v1/members/email-availability",
                                                "/api/auth/signup",
                                                "/api/v1/auth/signup",
                                                "/api/v1/csrf",
                                                "/api/resorts",
                                                "/api/v1/master/resorts",
                                                "/api/riding-styles",
                                                "/api/v1/master/riding-styles",
                                                "/api/v1/resort-cams",
                                                "/api/v1/resort-cams/*/weather",
                                                "/api/v1/slope-status",
                                                "/api/posts",
                                                "/api/posts/**",
                                                "/api/v1/posts",
                                                "/api/v1/posts/**",
                                                "/api/comments",
                                                "/api/comments/**",
                                                "/api/v1/comments",
                                                "/api/v1/comments/**",
                                                "/ws-chat",
                                                "/ws-chat/**",
                                                "/api/v1/chat/**",
                                                "/api/v1/public/**")
                                        .permitAll()
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/v1/admin/search/evidence",
                                                "/api/v1/admin/search/evidence/*",
                                                // IKA-232 주간 포인트 랭킹. 공개 전이라 관리자와 READ 토큰만 읽는다.
                                                "/api/v1/admin/points/rankings/weekly")
                                        .hasAnyAuthority(
                                                Role.ROLE_ADMIN.getKey(),
                                                ApiTokenScope.READ.getAuthority())
                                        .requestMatchers(HttpMethod.POST, "/api/v1/answer-drafts")
                                        .hasAnyAuthority(
                                                Role.ROLE_ADMIN.getKey(),
                                                ApiTokenScope.DRAFT.getAuthority())
                                        .requestMatchers(HttpMethod.GET, "/api/v1/answer-drafts/*")
                                        .hasAnyAuthority(
                                                Role.ROLE_ADMIN.getKey(),
                                                ApiTokenScope.DRAFT.getAuthority())
                                        .requestMatchers("/api/v1/answer-drafts/**")
                                        .denyAll()
                                        .requestMatchers("/api/admin/**", "/api/v1/admin/**")
                                        .hasRole("ADMIN")
                                        .anyRequest()
                                        .authenticated());

        return http.build();
    }
}
