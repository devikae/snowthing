package com.ikae.snowthing.domain.firstcome.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 선착순 이벤트 설정 (IKA-231).
 *
 * @param enabled 꺼져 있으면 신청 API가 503을 돌려주고, 스트림 소비자도 레디스를 부르지 않는다. 기본 꺼짐
 * @param claimIdle 다른 소비자가 가져간 뒤 이만큼 ACK가 없으면 죽은 것으로 보고 가져온다
 * @param maxDeliveries 이만큼 전달해도 기록하지 못하면 격리 스트림으로 옮긴다
 * @param batchSize 한 번에 읽는 스트림 항목 수
 */
@ConfigurationProperties(prefix = "snowthing.first-come")
public record FirstComeProperties(
        boolean enabled, Duration claimIdle, int maxDeliveries, int batchSize) {

    public FirstComeProperties {
        if (claimIdle == null || claimIdle.isZero() || claimIdle.isNegative()) {
            claimIdle = Duration.ofSeconds(30);
        }
        if (maxDeliveries <= 0) {
            maxDeliveries = 5;
        }
        if (batchSize <= 0) {
            batchSize = 50;
        }
    }
}
