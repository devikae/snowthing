package com.ikae.snowthing.domain.point.lookup;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 포인트 서비스 조회 설정(IKA-132, 설계 01_point_sqs.md 4장). 둘 중 하나라도 비어 있으면 호출하지 않고 "지금 모름"을 돌려준다.
 *
 * @param baseUrl 포인트 서비스 주소. 운영은 컴포즈 네트워크의 http://point-service:8081
 * @param tokenSecret 단기 서명 토큰 비밀값. 봇 위임 토큰과 다른 값이고 32바이트 이상이어야 한다
 */
@ConfigurationProperties(prefix = "snowthing.point.lookup")
public record PointLookupProperties(String baseUrl, String tokenSecret) {

    public PointLookupProperties {
        baseUrl = baseUrl != null ? baseUrl.trim() : "";
        tokenSecret = tokenSecret != null ? tokenSecret : "";
    }
}
