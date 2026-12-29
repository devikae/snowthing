package com.ikae.snowthing.domain.auth.partner;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 다른 앱(파트너)이 눈팅 계정으로 로그인하는 설정(파우더스 계정 연결).
 *
 * <p>클라이언트는 설정 파일에만 둔다. 지금은 파우더스 하나뿐이고, 비밀값은 환경변수로 받아야 해 DB 테이블보다 설정이 맞다. 앱 로그인의 반환 주소 허용 목록({@code
 * snowthing.auth.app})과 같은 방식이다.
 *
 * @param pairwiseSecret 파트너별 가명 ID(HMAC)를 만드는 비밀값. 비어 있으면 모든 파트너가 꺼진다
 * @param clients 클라이언트 ID별 설정
 * @param requestTtl 인가 시작부터 동의를 마칠 때까지 기다리는 시간(로그인, 가입 포함)
 * @param codeTtl 1회용 교환 코드의 수명
 */
@ConfigurationProperties(prefix = "snowthing.auth.partner")
public record PartnerAuthProperties(
        String pairwiseSecret,
        Map<String, Client> clients,
        @DefaultValue("15m") Duration requestTtl,
        @DefaultValue("60s") Duration codeTtl) {

    static final int MIN_SECRET_BYTES = 32;

    public PartnerAuthProperties {
        pairwiseSecret = pairwiseSecret == null ? "" : pairwiseSecret.trim();
        clients = clients == null ? Map.of() : Map.copyOf(clients);
        if (!pairwiseSecret.isEmpty() && bytes(pairwiseSecret) < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "snowthing.auth.partner.pairwise-secret must be at least 32 bytes");
        }
        clients.forEach(
                (id, client) -> {
                    if (client.enabled() && bytes(client.clientSecret()) < MIN_SECRET_BYTES) {
                        throw new IllegalStateException(
                                "partner client secret must be at least 32 bytes: " + id);
                    }
                    if (client.webhookEnabled()
                            && bytes(client.webhookSecret()) < MIN_SECRET_BYTES) {
                        throw new IllegalStateException(
                                "partner webhook secret must be at least 32 bytes: " + id);
                    }
                });
    }

    /** 켜진 클라이언트만 준다. 가명 ID 비밀값이 없으면 아무것도 켜지지 않는다. */
    public Optional<Client> client(String clientId) {
        if (clientId == null || pairwiseSecret.isEmpty()) {
            return Optional.empty();
        }
        Client client = clients.get(clientId);
        return client != null && client.enabled() ? Optional.of(client) : Optional.empty();
    }

    /** 이름을 보여 줄 때 쓴다. 꺼진 클라이언트도 이름은 준다(연결된 앱 목록). */
    public String displayName(String clientId) {
        Client client = clients.get(clientId);
        return client == null || client.name() == null || client.name().isBlank()
                ? clientId
                : client.name();
    }

    private static int bytes(String value) {
        return value == null ? 0 : value.getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * @param name 동의 화면과 연결된 앱 목록에 보일 이름
     * @param clientSecret 서버끼리 코드를 교환할 때 받는 비밀값. 비어 있으면 이 클라이언트는 꺼진다
     * @param redirectUris 동의 뒤 코드를 보낼 수 있는 주소. 글자 그대로 같은 주소만 받는다
     * @param webhookUrl 탈퇴, 연결 해제 알림을 보낼 주소. 비어 있으면 보내지 않는다
     * @param webhookSecret 알림 서명(HMAC-SHA256) 비밀값
     */
    public record Client(
            String name,
            String clientSecret,
            List<String> redirectUris,
            String webhookUrl,
            String webhookSecret) {

        public Client {
            clientSecret = clientSecret == null ? "" : clientSecret.trim();
            redirectUris =
                    redirectUris == null
                            ? List.of()
                            : redirectUris.stream()
                                    .map(String::trim)
                                    .filter(uri -> !uri.isEmpty())
                                    .toList();
            webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
            webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
        }

        public boolean enabled() {
            return !clientSecret.isEmpty() && !redirectUris.isEmpty();
        }

        public boolean webhookEnabled() {
            return !webhookUrl.isEmpty();
        }

        public boolean allowsRedirect(String redirectUri) {
            return redirectUri != null && redirectUris.contains(redirectUri);
        }
    }
}
