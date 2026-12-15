package com.ikae.snowthing.domain.point.lookup;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import com.ikae.snowthing.domain.point.dto.MyPointResponse;

import lombok.extern.slf4j.Slf4j;

/**
 * 포인트 서비스에서 한 회원의 잔액을 읽는다(설계 01_point_sqs.md 4장). 실패는 예외로 올리지 않고 {@link
 * MyPointResponse#unavailable()}로 바꾼다. 잔액은 화면 한 칸이라, 포인트 서비스가 죽어도 내 정보 화면과 나머지 기능은 그대로여야 한다.
 *
 * <p>시간 제한: 연결 0.5초, 응답 1초. 포인트 서비스는 같은 호스트의 컨테이너라 정상이면 연결은 밀리초 단위로 끝나고, 조회는 기본 키 한 행이라 응답도 수십
 * 밀리초다. 그보다 길게 걸리면 이미 정상이 아니라고 보고 요청 스레드를 오래 붙잡지 않는다. 최악은 연결 0.5초 + 응답 1초다.
 *
 * <p>재시도하지 않는다. 요청 경로에서 다시 부르면 장애 때 기다림만 두 배가 되고, 조회는 다음 화면 진입 때 다시 부르면 된다.
 */
@Slf4j
@Component
@EnableConfigurationProperties(PointLookupProperties.class)
public class PointBalanceClient {

    static final Duration CONNECT_TIMEOUT = Duration.ofMillis(500);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(1);
    private static final String PATH = "/internal/points/{memberId}";

    private final PointServiceTokenIssuer tokenIssuer;
    private final RestClient restClient;

    public PointBalanceClient(
            PointLookupProperties properties, PointServiceTokenIssuer tokenIssuer) {
        this.tokenIssuer = tokenIssuer;
        URI baseUrl = parseBaseUrl(properties.baseUrl());
        if (baseUrl == null || !tokenIssuer.isConfigured()) {
            // 비밀값이나 주소가 없으면 기동은 하고 조회만 끈다. 비밀값 자체는 로그에 남기지 않는다.
            log.warn(
                    "point lookup disabled: baseUrlConfigured={}, tokenSecretConfigured={}",
                    baseUrl != null,
                    tokenIssuer.isConfigured());
            this.restClient = null;
            return;
        }
        this.restClient = restClient(baseUrl);
    }

    /** 주간 랭킹 조회(PointRankingClient)도 같은 시간 제한과 HTTP 설정을 쓴다. */
    static RestClient restClient(URI baseUrl) {
        // HTTP/1.1로 고정한다. 기본값(HTTP/2)은 평문 주소에서 업그레이드 협상을 먼저 시도한다.
        HttpClient httpClient =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(CONNECT_TIMEOUT)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder()
                .baseUrl(baseUrl.toString())
                .requestFactory(requestFactory)
                .build();
    }

    public MyPointResponse fetch(long memberId) {
        if (restClient == null) {
            return MyPointResponse.unavailable();
        }
        long started = System.nanoTime();
        try {
            BalanceBody body =
                    restClient
                            .get()
                            .uri(PATH, memberId)
                            .header(
                                    HttpHeaders.AUTHORIZATION,
                                    "Bearer " + tokenIssuer.issue(memberId))
                            .retrieve()
                            .body(BalanceBody.class);
            if (body == null
                    || body.memberId() == null
                    || body.memberId() != memberId
                    || body.balance() == null
                    || body.balance() < 0) {
                warn(memberId, started, "unexpected body");
                return MyPointResponse.unavailable();
            }
            return MyPointResponse.of(body.balance());
        } catch (HttpStatusCodeException exception) {
            // 401은 비밀값이 두 앱에서 어긋났다는 뜻이라 운영자가 봐야 한다. 응답 본문은 남기지 않는다.
            warn(memberId, started, "status " + exception.getStatusCode().value());
            return MyPointResponse.unavailable();
        } catch (RuntimeException exception) {
            // 연결 거부, 시간 초과(ResourceAccessException), 본문 해석 실패. 예외 메시지에는 토큰이 들어가지 않는다.
            warn(memberId, started, exception.getClass().getSimpleName());
            return MyPointResponse.unavailable();
        }
    }

    private static void warn(long memberId, long started, String reason) {
        log.warn(
                "point lookup unavailable: memberId={}, reason={}, elapsedMs={}",
                memberId,
                reason,
                Duration.ofNanos(System.nanoTime() - started).toMillis());
    }

    static URI parseBaseUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            boolean http = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
            return http && uri.getHost() != null ? uri : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    record BalanceBody(Long memberId, Long balance) {}
}
