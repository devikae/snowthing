package com.ikae.snowthing.domain.auth.partner;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

/**
 * 파트너 인가 요청과 1회용 코드를 Redis에 둔다. 앱 로그인 코드({@code AppLoginCodeStore})와 같은 방식이다.
 *
 * <ul>
 *   <li>요청 {@code auth:partner-req:{id}}: 동의 화면이 읽는 클라이언트, 반환 주소, PKCE challenge, state. 로그인과 가입을
 *       거칠 수 있어 {@code request-ttl}(기본 15분) 동안 둔다. 동의하거나 거절하면 {@code GETDEL}로 지운다.
 *   <li>코드 {@code auth:partner-code:{code}}: 클라이언트, challenge, 회원 공개 ID. {@code code-ttl}(기본 60초),
 *       꺼낼 때 지워 한 번만 쓴다.
 *   <li>id와 코드는 32바이트 무작위 값이다. 값의 각 칸에는 줄바꿈이 들어갈 수 없어(허용 목록 주소, base64url, 검사한 state) 줄바꿈으로 나눈다.
 * </ul>
 */
@Component
public class PartnerAuthorizationStore {

    static final String REQUEST_PREFIX = "auth:partner-req:";
    static final String CODE_PREFIX = "auth:partner-code:";
    private static final int RANDOM_BYTES = 32;
    private static final int MAX_KEY_LENGTH = 128;

    private final StringRedisTemplate redis;
    private final PartnerAuthProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public PartnerAuthorizationStore(StringRedisTemplate redis, PartnerAuthProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public String saveRequest(PendingRequest request) {
        String id = randomToken();
        String value =
                String.join(
                        "\n",
                        request.clientId(),
                        request.redirectUri(),
                        request.codeChallenge(),
                        request.state());
        try {
            redis.opsForValue().set(REQUEST_PREFIX + id, value, properties.requestTtl());
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        return id;
    }

    public Optional<PendingRequest> peekRequest(String id) {
        if (!validKey(id)) {
            return Optional.empty();
        }
        try {
            return parseRequest(redis.opsForValue().get(REQUEST_PREFIX + id));
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
    }

    /** 한 번만 꺼낸다. 같은 요청으로 두 번 동의해 코드를 두 개 받지 못한다. */
    public Optional<PendingRequest> consumeRequest(String id) {
        if (!validKey(id)) {
            return Optional.empty();
        }
        try {
            return parseRequest(redis.opsForValue().getAndDelete(REQUEST_PREFIX + id));
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
    }

    public String issueCode(String clientId, String codeChallenge, String publicId) {
        String code = randomToken();
        try {
            redis.opsForValue()
                    .set(
                            CODE_PREFIX + code,
                            String.join("\n", clientId, codeChallenge, publicId),
                            properties.codeTtl());
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        return code;
    }

    public Optional<IssuedCode> consumeCode(String code) {
        if (!validKey(code)) {
            return Optional.empty();
        }
        String value;
        try {
            value = redis.opsForValue().getAndDelete(CODE_PREFIX + code);
        } catch (RuntimeException exception) {
            throw new CustomException(ErrorCode.TOKEN_STORE_UNAVAILABLE);
        }
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split("\n", -1);
        return parts.length == 3
                ? Optional.of(new IssuedCode(parts[0], parts[1], parts[2]))
                : Optional.empty();
    }

    private static Optional<PendingRequest> parseRequest(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split("\n", -1);
        return parts.length == 4
                ? Optional.of(new PendingRequest(parts[0], parts[1], parts[2], parts[3]))
                : Optional.empty();
    }

    private static boolean validKey(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_KEY_LENGTH;
    }

    private String randomToken() {
        byte[] bytes = new byte[RANDOM_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public record PendingRequest(
            String clientId, String redirectUri, String codeChallenge, String state) {}

    public record IssuedCode(String clientId, String codeChallenge, String publicId) {}
}
