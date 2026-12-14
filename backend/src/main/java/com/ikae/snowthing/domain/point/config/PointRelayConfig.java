package com.ikae.snowthing.domain.point.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ikae.snowthing.domain.point.relay.DisabledPointEventSender;
import com.ikae.snowthing.domain.point.relay.PointEventSender;
import com.ikae.snowthing.domain.point.relay.SqsPointEventSender;

import lombok.extern.slf4j.Slf4j;

/** 포인트 이벤트 발신기. 릴레이 플래그가 켜져 있고 큐 주소가 있을 때만 SQS 클라이언트를 만든다. */
@Slf4j
@Configuration
@EnableConfigurationProperties(PointRelayProperties.class)
public class PointRelayConfig {

    @Bean
    public PointEventSender pointEventSender(PointRelayProperties properties) {
        if (!properties.enabled()) {
            return new DisabledPointEventSender();
        }
        if (properties.queueUrl().isEmpty()) {
            log.warn("point relay is enabled but SNOWTHING_POINT_QUEUE_URL is empty; not sending");
            return new DisabledPointEventSender();
        }
        log.info(
                "point relay enabled: customEndpoint={}, batchSize={}",
                !properties.sqsEndpoint().isEmpty(),
                properties.batchSize());
        return new SqsPointEventSender(
                SqsPointEventSender.createClient(properties), properties.queueUrl());
    }
}
