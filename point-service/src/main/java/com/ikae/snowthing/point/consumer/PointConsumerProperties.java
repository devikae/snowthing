package com.ikae.snowthing.point.consumer;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 적립 큐 소비자 설정 (IKA-131, 설계 01_point_sqs.md 7장과 10장).
 *
 * @param enabled 소비자를 돌리는지. false면 큐를 읽지 않는다
 * @param queueUrl 읽을 큐 주소. 비어 있으면 켜져 있어도 읽지 않고 시작 로그에 경고를 남긴다
 * @param sqsEndpoint 비어 있으면 실제 SQS. 로컬과 테스트에서 ElasticMQ 주소를 넣는다
 * @param region SQS 리전
 * @param waitTimeSeconds 롱 폴링 대기 시간. SQS 최대값 20초
 * @param maxMessages 한 번에 받을 최대 메시지 수. SQS 최대값 10
 * @param shutdownTimeout 종료 신호를 받은 뒤 처리 중인 메시지를 기다리는 최대 시간
 */
@ConfigurationProperties(prefix = "snowthing.point.consumer")
public record PointConsumerProperties(
        boolean enabled,
        String queueUrl,
        String sqsEndpoint,
        String region,
        int waitTimeSeconds,
        int maxMessages,
        Duration shutdownTimeout) {

    public PointConsumerProperties {
        queueUrl = queueUrl != null ? queueUrl.trim() : "";
        sqsEndpoint = sqsEndpoint != null ? sqsEndpoint.trim() : "";
        region = region == null || region.isBlank() ? "ap-northeast-2" : region.trim();
        waitTimeSeconds = waitTimeSeconds > 0 ? Math.min(waitTimeSeconds, 20) : 20;
        maxMessages = maxMessages > 0 ? Math.min(maxMessages, 10) : 10;
        shutdownTimeout = shutdownTimeout != null ? shutdownTimeout : Duration.ofSeconds(15);
    }

    /** 켜져 있고 큐 주소가 있을 때만 읽는다. */
    public boolean active() {
        return enabled && !queueUrl.isEmpty();
    }
}
