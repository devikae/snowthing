package com.ikae.snowthing.domain.push.config;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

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
        // 연결과 헤더(timeout)에 본문 읽기까지 더한 전체 마감.
        Duration deadline = properties.timeout().multipliedBy(2);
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
            // 요청 timeout은 응답 헤더까지만 잰다. 본문이 멈춰도 풀 스레드가 묶이지 않게 본문까지 포함한 마감을 따로 건다.
            CompletableFuture<HttpResponse<String>> pending =
                    client.sendAsync(
                            request.build(),
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            HttpResponse<String> response;
            try {
                response = pending.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                pending.cancel(true);
                throw new HttpTimeoutException("Expo 응답이 " + deadline + " 안에 끝나지 않았습니다.");
            } catch (ExecutionException e) {
                if (e.getCause() instanceof IOException io) {
                    throw io;
                }
                throw new IOException(e.getCause());
            }
            return new ExpoPushClient.Response(response.statusCode(), response.body());
        };
    }
}
