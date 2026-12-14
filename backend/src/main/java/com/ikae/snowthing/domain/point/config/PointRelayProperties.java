package com.ikae.snowthing.domain.point.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 포인트 이벤트 릴레이 설정 (IKA-131, 설계 01_point_sqs.md 6장과 10장). 적재 플래그({@code
 * snowthing.point.enqueue-enabled})와 따로 켠다. 적재만 켜서 행이 쌓이는지 보고, 릴레이를 켜서 적립까지 본다.
 *
 * @param enabled 릴레이를 돌리는지. false면 워커가 DB를 건드리지 않고 행은 PENDING으로 쌓인다
 * @param queueUrl 보낼 큐 주소. 비어 있으면 켜져 있어도 보내지 않고 시작 로그에 경고를 남긴다
 * @param sqsEndpoint 비어 있으면 실제 SQS. 로컬과 테스트에서 ElasticMQ나 가짜 서버 주소를 넣는다
 * @param region SQS 리전
 * @param batchSize 한 번에 선점해 SendMessageBatch 한 번으로 보낼 최대 행 수. SQS 상한이 10이다
 * @param lease 선점한 행의 소유 유지 시간. SQS 호출 전체 제한 시간보다 충분히 길어야 한다
 * @param retryBaseDelay 재시도 백오프 기본값
 * @param retryMaxDelay 재시도 백오프 상한. 재시도 횟수 상한은 두지 않는다
 * @param retention SENT 행 보관 기간. FAILED는 운영 확인용으로 지우지 않는다
 * @param attemptTimeout HTTP 시도 한 번의 제한 시간
 * @param callTimeout SDK 재시도를 포함한 호출 전체 제한 시간
 */
@ConfigurationProperties(prefix = "snowthing.point.relay")
public record PointRelayProperties(
        boolean enabled,
        String queueUrl,
        String sqsEndpoint,
        String region,
        int batchSize,
        Duration lease,
        Duration retryBaseDelay,
        Duration retryMaxDelay,
        Duration retention,
        Duration attemptTimeout,
        Duration callTimeout) {

    public PointRelayProperties {
        queueUrl = queueUrl != null ? queueUrl.trim() : "";
        sqsEndpoint = sqsEndpoint != null ? sqsEndpoint.trim() : "";
        region = region == null || region.isBlank() ? "ap-northeast-2" : region.trim();
        batchSize = batchSize > 0 ? Math.min(batchSize, 10) : 10;
        lease = lease != null ? lease : Duration.ofSeconds(30);
        retryBaseDelay = retryBaseDelay != null ? retryBaseDelay : Duration.ofSeconds(5);
        retryMaxDelay = retryMaxDelay != null ? retryMaxDelay : Duration.ofMinutes(5);
        retention = retention != null ? retention : Duration.ofDays(7);
        attemptTimeout = attemptTimeout != null ? attemptTimeout : Duration.ofSeconds(2);
        callTimeout = callTimeout != null ? callTimeout : Duration.ofSeconds(5);
    }
}
