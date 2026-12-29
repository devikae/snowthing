package com.ikae.snowthing.domain.aianswer.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.ikae.snowthing.domain.aianswer.config.AiAnswerProperties.Provider;
import com.ikae.snowthing.domain.aianswer.llm.HttpLlmClient;
import com.ikae.snowthing.domain.aianswer.llm.LlmClient;
import com.ikae.snowthing.domain.aianswer.llm.LlmClients;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Configuration
@EnableConfigurationProperties(AiAnswerProperties.class)
public class AiAnswerConfig {

    /** LLM 호출 전용 풀. 게시판 요청을 처리하는 Tomcat 스레드와 나눈다. 가득 차면 거절하고, 호출한 쪽이 검색 결과로 답한다. */
    @Bean("aiAnswerExecutor")
    public ThreadPoolTaskExecutor aiAnswerExecutor(AiAnswerProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.poolSize());
        executor.setMaxPoolSize(properties.poolSize());
        executor.setQueueCapacity(properties.queueCapacity());
        executor.setAllowCoreThreadTimeOut(true);
        executor.setThreadNamePrefix("ai-answer-");
        return executor;
    }

    /** 순서대로 시도할 제공자. 주소, 모델, 키 중 하나라도 비어 있으면 뺀다. */
    @Bean
    public LlmClients llmClients(AiAnswerProperties properties) {
        List<LlmClient> clients = new ArrayList<>();
        add(clients, "primary", properties.primary());
        add(clients, "secondary", properties.secondary());
        if (properties.enabled() && clients.isEmpty()) {
            log.warn("ai answer is enabled but no provider is configured; only search results");
        }
        return new LlmClients(clients);
    }

    private static void add(List<LlmClient> clients, String name, Provider provider) {
        if (provider != null && provider.configured()) {
            clients.add(new HttpLlmClient(name, provider));
        }
    }
}
