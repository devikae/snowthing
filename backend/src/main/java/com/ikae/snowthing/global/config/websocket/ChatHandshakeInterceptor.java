package com.ikae.snowthing.global.config.websocket;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

import com.ikae.snowthing.global.security.CustomUserDetails;
import com.ikae.snowthing.global.security.token.AccessTokenService;
import com.ikae.snowthing.global.security.token.TokenCookieIssuer;
import com.ikae.snowthing.global.web.ClientIpResolver;

import lombok.RequiredArgsConstructor;

/**
 * 채팅 핸드셰이크에 접속 IP와 로그인 묶음 id를 붙인다.
 *
 * <p>IKA-138: 핸드셰이크 HTTP 요청에도 액세스 토큰 필터가 돌아 쿠키가 유효하면 회원 Principal로, 없거나 만료면 비회원으로 붙는다. 토큰으로 인증된
 * 연결에는 HTTP 세션 id 대신 액세스 토큰의 {@code sid}(리프레시 family id)를 담아 로그아웃이 그 연결만 끊게 한다. 세션으로 인증된 연결은 T7까지
 * 지금처럼 HTTP 세션 id를 담는다. 다른 사이트의 연결은 WebSocketConfig의 Origin 검사가 막는다. 토큰을 주소 쿼리로 받지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ChatHandshakeInterceptor extends HttpSessionHandshakeInterceptor {

    public static final String ATTR_CLIENT_IP = "clientIp";
    public static final String ATTR_HTTP_SESSION_ID = "httpSessionId";
    public static final String ATTR_TOKEN_SID = "tokenSid";

    private final ClientIpResolver clientIpResolver;
    private final AccessTokenService accessTokenService;
    private final TokenCookieIssuer tokenCookieIssuer;

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes)
            throws Exception {
        super.beforeHandshake(request, response, wsHandler, attributes);

        if (request instanceof ServletServerHttpRequest servletRequest) {
            HttpServletRequest httpServletRequest = servletRequest.getServletRequest();
            String clientIp = clientIpResolver.resolve(httpServletRequest);
            attributes.put(ATTR_CLIENT_IP, clientIp);
            if (httpServletRequest.getSession(false) != null) {
                attributes.put(ATTR_HTTP_SESSION_ID, httpServletRequest.getSession(false).getId());
            }
            putTokenSid(httpServletRequest, attributes);
        }

        return true;
    }

    /** 유효한 액세스 토큰이 지금 인증된 회원의 것이면 그 sid를 담는다. 세션이 다른 회원으로 인증했으면 담지 않는다. */
    private void putTokenSid(HttpServletRequest request, Map<String, Object> attributes) {
        if (!accessTokenService.isEnabled()) {
            return;
        }
        String publicId = authenticatedPublicId(request);
        if (publicId == null) {
            return;
        }
        accessTokenService
                .verify(tokenCookieIssuer.readAccessCookie(request))
                .filter(claims -> publicId.equals(claims.publicId()))
                .ifPresent(claims -> attributes.put(ATTR_TOKEN_SID, claims.sessionId()));
    }

    private static String authenticatedPublicId(HttpServletRequest request) {
        if (request.getUserPrincipal() instanceof Authentication authentication
                && authentication.getPrincipal() instanceof CustomUserDetails user) {
            return user.getPublicId();
        }
        return null;
    }
}
