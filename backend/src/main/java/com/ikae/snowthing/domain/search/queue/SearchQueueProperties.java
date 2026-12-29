package com.ikae.snowthing.domain.search.queue;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 검색 색인 이벤트를 SQS로 보내고 받는 설정 (IKA-236). {@code snowthing.search.indexer.transport=sqs}(기본값)일 때 쓴다.
 *
 * @param queueUrl 큐 주소. transport가 sqs인데 비어 있으면 시작이 실패한다
 * @param sqsEndpoint 비어 있으면 실제 SQS. 로컬과 테스트에서 ElasticMQ 주소를 넣는다
 * @param waitTimeSeconds 롱 폴링 대기 시간
 * @param lease 고른 행을 다른 릴레이가 못 가져가게 하는 시간. 전송 제한 시간보다 길어야 한다
 * @param resendAfter 보낸 뒤 이 시간이 지나도 DONE이 아니면 다시 보낸다
 * @param retryDelay 전송에 실패했을 때 다시 보낼 때까지의 시간
 */
@ConfigurationProperties(prefix = "snowthing.search.queue")
public record SearchQueueProperties(
        String queueUrl,
        String sqsEndpoint,
        String region,
        int waitTimeSeconds,
        Duration lease,
        Duration resendAfter,
        Duration retryDelay) {

    public SearchQueueProperties {
        queueUrl = queueUrl != null ? queueUrl.strip() : "";
        sqsEndpoint = sqsEndpoint != null ? sqsEndpoint.strip() : "";
        region = region == null || region.isBlank() ? "ap-northeast-2" : region.strip();
        waitTimeSeconds = waitTimeSeconds > 0 ? Math.min(waitTimeSeconds, 20) : 20;
        lease = lease != null ? lease : Duration.ofSeconds(30);
        resendAfter = resendAfter != null ? resendAfter : Duration.ofMinutes(5);
        retryDelay = retryDelay != null ? retryDelay : Duration.ofSeconds(5);
    }
}
