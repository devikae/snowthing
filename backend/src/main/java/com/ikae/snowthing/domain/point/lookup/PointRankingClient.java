package com.ikae.snowthing.domain.point.lookup;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import lombok.extern.slf4j.Slf4j;

/**
 * 포인트 서비스에서 주간 랭킹을 읽는다 (IKA-232). 잔액 조회(PointBalanceClient)와 같은 주소, 비밀값, 시간 제한(연결 0.5초, 응답 1초)을 쓰고
 * 재시도하지 않는다.
 *
 * <p>실패는 예외로 올리지 않고 빈 값으로 돌려준다. 부르는 쪽이 available: false로 답한다.
 */
@Slf4j
@Component
public class PointRankingClient {

    private static final String PATH = "/internal/rankings/weekly";

    private final PointServiceTokenIssuer tokenIssuer;
    private final RestClient restClient;

    public PointRankingClient(
            PointLookupProperties properties, PointServiceTokenIssuer tokenIssuer) {
        this.tokenIssuer = tokenIssuer;
        URI baseUrl = PointBalanceClient.parseBaseUrl(properties.baseUrl());
        this.restClient =
                baseUrl != null && tokenIssuer.isConfigured()
                        ? PointBalanceClient.restClient(baseUrl)
                        : null;
    }

    /**
     * @param memberId 순위를 함께 볼 회원. 없으면 null
     * @param weekStart 지난 주를 볼 때 그 주 월요일. 이번 주면 null
     */
    public Optional<RankingBody> fetch(int limit, Long memberId, LocalDate weekStart) {
        if (restClient == null) {
            return Optional.empty();
        }
        long started = System.nanoTime();
        try {
            RankingBody body =
                    restClient
                            .get()
                            .uri(builder -> uri(builder, limit, memberId, weekStart))
                            .header(
                                    HttpHeaders.AUTHORIZATION,
                                    "Bearer " + tokenIssuer.issueRankingRead())
                            .retrieve()
                            .body(RankingBody.class);
            if (body == null
                    || body.weekStart() == null
                    || body.weekEnd() == null
                    || body.source() == null
                    || body.entries() == null
                    || body.entries().stream().anyMatch(entry -> entry == null)) {
                warn(started, "unexpected body");
                return Optional.empty();
            }
            return Optional.of(body);
        } catch (HttpStatusCodeException exception) {
            warn(started, "status " + exception.getStatusCode().value());
            return Optional.empty();
        } catch (RuntimeException exception) {
            warn(started, exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static URI uri(UriBuilder builder, int limit, Long memberId, LocalDate weekStart) {
        builder.path(PATH).queryParam("limit", limit);
        if (memberId != null) {
            builder.queryParam("memberId", memberId);
        }
        if (weekStart != null) {
            builder.queryParam("weekStart", weekStart);
        }
        return builder.build();
    }

    private static void warn(long started, String reason) {
        log.warn(
                "point ranking unavailable: reason={}, elapsedMs={}",
                reason,
                Duration.ofNanos(System.nanoTime() - started).toMillis());
    }

    /** point-service InternalRankingController.WeeklyRankingBody와 같은 모양이다. */
    public record RankingBody(
            LocalDate weekStart,
            LocalDate weekEnd,
            String source,
            List<Entry> entries,
            Entry member) {}

    /** rank가 null이면 그 주 순위에 없다. */
    public record Entry(Long rank, long memberId, long points) {}
}
