package com.ikae.snowthing.domain.search.queue;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import com.ikae.snowthing.domain.search.repository.SearchOutboxRepository;
import com.ikae.snowthing.domain.search.service.SearchEmbeddingIndexer;
import com.ikae.snowthing.domain.search.service.SearchOutboxProcessor;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

/**
 * 색인 이벤트를 SQS로 보내는 릴레이와 받는 소비자를 만든다(기본값 sqs). transport가 db면 만들지 않고 폴링 처리기가 돈다. 색인을 끈 서버({@code
 * indexer.enabled=false})에서는 transport와 관계없이 만들지 않는다.
 */
@Configuration
@EnableConfigurationProperties(SearchQueueProperties.class)
@ConditionalOnProperty(
        name = "snowthing.search.indexer.enabled",
        havingValue = "true",
        matchIfMissing = true)
@ConditionalOnProperty(
        name = "snowthing.search.indexer.transport",
        havingValue = "sqs",
        matchIfMissing = true)
public class SearchQueueConfig {

    /** 롱 폴링은 최대 20초를 기다리므로 그보다 길게 둔다. */
    private static final Duration RECEIVE_TIMEOUT = Duration.ofSeconds(25);

    private static final Duration SEND_TIMEOUT = Duration.ofSeconds(5);

    @Bean
    public SearchQueueRelay searchQueueRelay(
            SearchQueueProperties properties,
            SearchOutboxRepository outbox,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        return new SearchQueueRelay(
                createClient(properties, SEND_TIMEOUT),
                properties,
                outbox,
                clock,
                transactionManager);
    }

    @Bean
    public SearchQueueConsumer searchQueueConsumer(
            SearchQueueProperties properties, SearchOutboxProcessor processor) {
        return new SearchQueueConsumer(
                createClient(properties, RECEIVE_TIMEOUT), properties, processor);
    }

    @Bean
    public SearchEmbeddingRefresher searchEmbeddingRefresher(SearchEmbeddingIndexer indexer) {
        return new SearchEmbeddingRefresher(indexer);
    }

    static SqsClient createClient(SearchQueueProperties properties, Duration timeout) {
        if (properties.queueUrl().isEmpty()) {
            throw new IllegalStateException(
                    "SNOWTHING_SEARCH_QUEUE_URL is required when transport is sqs");
        }
        SqsClientBuilder builder =
                SqsClient.builder()
                        .region(Region.of(properties.region()))
                        .overrideConfiguration(config -> config.apiCallTimeout(timeout));
        if (!properties.sqsEndpoint().isEmpty()) {
            builder.endpointOverride(URI.create(properties.sqsEndpoint()))
                    .credentialsProvider(
                            StaticCredentialsProvider.create(
                                    AwsBasicCredentials.create("local", "local")));
        }
        return builder.build();
    }
}
