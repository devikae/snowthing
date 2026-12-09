package com.ikae.snowthing.point.lookup;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 백엔드 전용 잔액 조회(설계 4장). 브라우저는 부르지 않는다. 토큰 검사는 ServiceTokenInterceptor가 먼저 한다.
 *
 * <p>잔액은 point_account 기본 키로 한 행만 읽는다. 아직 적립이 없어 행이 없는 회원은 0점이다.
 */
@RestController
public class InternalPointController {

    private final JdbcClient jdbc;

    public InternalPointController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/internal/points/{memberId}")
    public PointBalanceResponse balance(@PathVariable long memberId) {
        long balance =
                jdbc.sql("SELECT balance FROM point_account WHERE member_id = :memberId")
                        .param("memberId", memberId)
                        .query(Long.class)
                        .optional()
                        .orElse(0L);
        return new PointBalanceResponse(memberId, balance);
    }

    public record PointBalanceResponse(long memberId, long balance) {}
}
