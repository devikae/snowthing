package com.ikae.snowthing.point.consumer;

import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ikae.snowthing.point.account.PointLedger;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

/** 소비자 빈. 꺼져 있거나 큐 주소가 없으면 SQS 클라이언트를 만들지 않고, 소비자도 시작하지 않는다. */
@Configuration
@EnableConfigurationProperties(PointConsumerProperties.class)
public class PointConsumerConfig {

    private static final Logger log = LoggerFactory.getLogger(PointConsumerConfig.class);

    @Bean
    public PointEventConsumer pointEventConsumer(
            PointConsumerProperties properties, PointLedger ledger, PointConsumerMetrics metrics) {
        if (properties.enabled() && properties.queueUrl().isEmpty()) {
            log.warn(
                    "point consumer is enabled but SNOWTHING_POINT_QUEUE_URL is empty; not consuming");
        }
        SqsClient client = properties.active() ? createClient(properties) : null;
        return new PointEventConsumer(client, properties, ledger, metrics);
    }

    /**
     * 롱 폴링(최대 20초)을 담는 클라이언트를 만든다. 시도 제한 시간을 대기 시간보다 길게 둔다. endpoint를 바꾼 경우(ElasticMQ)에는 서명만 맞추는 고정
     * 자격 증명을 쓰고, 그 밖에는 SDK 기본 체인(운영은 EC2 인스턴스 역할)이다.
     */
    public static SqsClient createClient(PointConsumerProperties properties) {
        SqsClientBuilder builder =
                SqsClient.builder()
                        .region(Region.of(properties.region()))
                        .overrideConfiguration(
                                ClientOverrideConfiguration.builder()
                                        .apiCallAttemptTimeout(
                                                java.time.Duration.ofSeconds(
                                                        properties.waitTimeSeconds() + 10L))
                                        .build());
        if (!properties.sqsEndpoint().isEmpty()) {
            builder.endpointOverride(URI.create(properties.sqsEndpoint()))
                    .credentialsProvider(
                            StaticCredentialsProvider.create(
                                    AwsBasicCredentials.create("local", "local")));
        }
        return builder.build();
    }
}
