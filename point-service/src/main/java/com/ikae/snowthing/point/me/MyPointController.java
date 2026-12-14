package com.ikae.snowthing.point.me;

import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 브라우저가 직접 부르는 내 포인트 조회(IKA-138). Nginx가 {@code /api/v1/points/**}를 point-service로 넘기고, 같은 출처라 액세스
 * 쿠키가 실린다.
 *
 * <ul>
 *   <li>토큰은 쿠키({@code SNOWTHING_ACCESS})로만 받는다. Authorization 헤더는 읽지 않는다. 이 서비스의 Bearer는 백엔드 내부
 *       토큰({@code /internal/**})의 몫이라 사용자 토큰과 섞지 않는다.
 *   <li>토큰이 없거나 틀리면 401 {@code AUTH_020}, 진짜 토큰인데 만료됐거나 mid가 없으면(배포 전 발급) 401 {@code AUTH_022}. 프론트
 *       공통 요청 함수가 AUTH_022일 때 재발급 뒤 다시 부른다(T5).
 *   <li>잔액만 돌려준다. 인증된 응답이라 캐시하지 않는다.
 * </ul>
 *
 * <p>백엔드 중계({@code GET /api/v1/members/me/points})는 이 경로가 운영에서 확인될 때까지 그대로 둔다.
 */
@RestController
public class MyPointController {

    private final UserTokenVerifier verifier;
    private final JdbcClient jdbc;
    private final String cookieName;

    public MyPointController(
            UserTokenVerifier verifier,
            JdbcClient jdbc,
            @Value("${snowthing.point.user-token.cookie-name:SNOWTHING_ACCESS}")
                    String cookieName) {
        this.verifier = verifier;
        this.jdbc = jdbc;
        this.cookieName = cookieName;
    }

    @GetMapping("/api/v1/points/me")
    public ResponseEntity<?> myPoints(HttpServletRequest request) {
        String token = readCookie(request);
        Optional<Long> memberId = verifier.verify(token);
        if (memberId.isEmpty()) {
            String code = verifier.needsRefresh(token) ? "AUTH_022" : "AUTH_020";
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("code", code));
        }
        long balance =
                jdbc.sql("SELECT balance FROM point_account WHERE member_id = :memberId")
                        .param("memberId", memberId.get())
                        .query(Long.class)
                        .optional()
                        .orElse(0L);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new MyPointResponse(balance));
    }

    private String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public record MyPointResponse(long balance) {}
}
