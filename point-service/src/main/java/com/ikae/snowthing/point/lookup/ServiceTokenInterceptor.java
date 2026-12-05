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
        if (verifier.allows(token, pathMemberId(request))) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }

    private static String pathMemberId(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        // 경로에 memberId가 없는 내부 API는 아직 없다. 생기면 그 API에 맞는 검사를 따로 정한다. 그 전까지는 거절한다.
        return variables instanceof Map<?, ?> map && map.get("memberId") instanceof String id
                ? id
                : null;
    }
}
