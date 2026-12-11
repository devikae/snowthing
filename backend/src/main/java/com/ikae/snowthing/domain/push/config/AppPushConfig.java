package com.ikae.snowthing.domain.push.config;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.ikae.snowthing.domain.push.service.ExpoPushClient;

import lombok.extern.slf4j.Slf4j;

/**
 * 앱 푸시 발송 풀과 Expo HTTP 클라이언트. 웹 푸시 풀과 나눠 Expo가 느려져도 웹 푸시와 요청 스레드가 밀리지 않게 한다.
 *
 * <p>대기열이 차면 그 발송은 버리고 경고만 남긴다. 알림은 DB에 이미 저장돼 있어 앱 안 알림 목록에서는 보인다.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(AppPushProperties.class)
public class AppPushConfig {

    @Bean("appPushTaskExecutor")
    public Executor appPushTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("app-push-");
        executor.setRejectedExecutionHandler(
                (task, pool) -> log.warn("앱 푸시 대기열이 가득 차 작업 한 건을 건너뜁니다."));
        executor.initialize();
        return executor;
    }

    @Bean
    public ExpoPushClient expoPushClient(AppPushProperties properties) {
        HttpClient client =
                HttpClient.newBuilder()
                        .connectTimeout(properties.timeout())
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        return (uri, json) -> {
            HttpRequest.Builder request =
                    HttpRequest.newBuilder(uri)
                            .timeout(properties.timeout())
                            .header("Content-Type", "application/json")
                            .header("Accept", "application/json")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            json, StandardCharsets.UTF_8));
            if (!properties.accessToken().isEmpty()) {
                request.header("Authorization", "Bearer " + properties.accessToken());
            }
            HttpResponse<String> response =
                    client.send(
                            request.build(),
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new ExpoPushClient.Response(response.statusCode(), response.body());
        };
    }
}
