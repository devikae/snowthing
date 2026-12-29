package com.ikae.snowthing.point.lookup;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * /internal/** 요청은 단기 서명 토큰이 있어야 컨트롤러에 닿는다. 포트를 127.0.0.1에만 열어도 같은 컴포즈 네트워크의 다른 컨테이너는 닿을 수 있어서 네트워크
 * 위치만 믿지 않는다(설계 4장).
 *
 * <p>필터가 아니라 인터셉터로 둔 이유: 토큰의 sub를 경로의 memberId와 비교해야 하는데, 인터셉터는 스프링이 이미 풀어 둔 경로 변수를 그대로 읽을 수 있다.
 * 거절은 이유와 상관없이 본문 없는 401 하나다.
 */
@Component
public class ServiceTokenInterceptor implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";
    private static final String RANKINGS_PATH = "/internal/rankings/";

    private final ServiceTokenVerifier verifier;

    public ServiceTokenInterceptor(ServiceTokenVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        String token =
                authorization != null && authorization.startsWith(BEARER)
                        ? authorization.substring(BEARER.length())
                        : null;
        // 랭킹은 특정 회원 경로가 아니라서 회원 번호 대신 랭킹 전용 scope와 sub를 본다(IKA-232).
        // 요청 주소 글자가 아니라 스프링이 실제로 고른 경로 패턴을 본다. "/internal/rankings/../points/1"처럼 주소 글자만 랭킹으로
        // 시작하고 실제로는 잔액 API로 가는 요청이 랭킹 토큰으로 통과하지 않게 한다.
        boolean allowed =
                matchedPattern(request).startsWith(RANKINGS_PATH)
                        ? verifier.allowsRankings(token)
                        : verifier.allows(token, pathMemberId(request));
        if (allowed) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }

    private static String matchedPattern(HttpServletRequest request) {
        return request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)
                        instanceof String pattern
                ? pattern
                : "";
    }

    private static String pathMemberId(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        // 경로에 memberId가 없는 내부 API는 랭킹뿐이고 위에서 따로 본다. 그 밖의 경로는 거절한다.
        return variables instanceof Map<?, ?> map && map.get("memberId") instanceof String id
                ? id
                : null;
    }
}
