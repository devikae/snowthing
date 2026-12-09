package com.ikae.snowthing.global.security.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * 리프레시 토큰을 Redis에 둔다(IKA-134, 설계 02_token.md 3장). T3는 발급, 저장, family 삭제만 한다. 재발급, 회전, 재사용 감지, 강제
 * 로그아웃은 T4다.
 *
 * <p>쿠키 값은 {@code {familyId}.{secret}}이다. familyId는 로그인(기기) 하나를 뜻하는 무작위 id이고 액세스 토큰의 {@code sid}
 * 클레임과 같다. secret은 32바이트(256비트) 무작위 값이고 Redis에는 SHA-256 해시만 둔다. Redis가 새도 쿠키를 만들어 낼 수 없다. 무작위 값이
 * 충분히 길어 비밀번호처럼 느린 해시가 필요 없다.
 *
 * <ul>
 *   <li>{@code auth:rt:fam:{familyId}} 해시: 회원 공개 ID, 지금 secret 해시, 바로 전 secret 해시(T4), 회전 시각(T4),
 *       auth_time, 관리자 여부, 처음 발급 시각. TTL 일반 30일, 관리자 min(60분, 처음 발급 + 8시간 - 지금)
 *   <li>{@code auth:rt:member:{memberPublicId}} 집합: 그 회원의 familyId 목록. 가장 긴 family TTL에 맞춰 연장한다. T4
 *       강제 로그아웃이 이 목록으로 회원의 family를 모두 지운다
 * </ul>
 */
@Component
public class RefreshTokenStore {

    static final String FAMILY_KEY_PREFIX = "auth:rt:fam:";
    static final String MEMBER_KEY_PREFIX = "auth:rt:member:";
    private static final int SECRET_BYTES = 32;

    // family 해시와 회원 목록을 한 번에 쓴다. 한쪽만 남는 상태가 생기지 않게 스크립트로 묶는다.
    // 회원 목록 TTL은 줄이지 않고 이 family TTL보다 짧을 때만 늘린다.
    private static final RedisScript<Long> STORE =
            RedisScript.of(
                    """
                    redis.call('HSET', KEYS[1], 'member', ARGV[1], 'current_hash', ARGV[2],
                      'previous_hash', '', 'rotated_at', '0', 'auth_time', ARGV[3], 'admin', ARGV[4],
                      'created_at', ARGV[5])
                    redis.call('PEXPIRE', KEYS[1], ARGV[6])
                    redis.call('SADD', KEYS[2], ARGV[7])
                    local ttl = redis.call('PTTL', KEYS[2])
                    if ttl < tonumber(ARGV[6]) then redis.call('PEXPIRE', KEYS[2], ARGV[6]) end
                    return 1
                    """,
                    Long.class);

    private static final RedisScript<Long> DELETE_FAMILY =
            RedisScript.of(
                    """
                    local member = redis.call('HGET', KEYS[1], 'member')
                    redis.call('DEL', KEYS[1])
                    if member then redis.call('SREM', ARGV[1] .. member, ARGV[2]) end
                    return 1
                    """,
                    Long.class);

    private final StringRedisTemplate redis;
    private final TokenAuthProperties properties;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public RefreshTokenStore(
            StringRedisTemplate redis, TokenAuthProperties properties, Clock clock) {
        this.redis = redis;
        this.properties = properties;
        this.clock = clock;
    }

    /** 새 family id. Redis 저장이 실패해도 액세스 토큰의 sid로 쓰도록 저장과 따로 만든다. */
    public static String newFamilyId() {
        return UUID.randomUUID().toString();
    }

    /** 이 family로 리프레시 토큰을 만들어 저장한다. Redis 오류는 그대로 던진다. 로그인을 막을지는 호출한 쪽이 정한다. */
    public IssuedRefreshToken issue(
            String familyId, String publicId, boolean admin, Instant authTime) {
        Instant now = clock.instant();
        String secret = randomSecret();
        Duration ttl = admin ? properties.adminRefreshIdleTtl() : properties.refreshTokenTtl();
        if (admin && ttl.compareTo(properties.adminRefreshAbsoluteTtl()) > 0) {
            ttl = properties.adminRefreshAbsoluteTtl();
        }
        redis.execute(
                STORE,
                List.of(FAMILY_KEY_PREFIX + familyId, MEMBER_KEY_PREFIX + publicId),
                publicId,
                hash(secret),
                Long.toString(authTime.getEpochSecond()),
                admin ? "1" : "0",
                Long.toString(now.toEpochMilli()),
                Long.toString(Math.max(1, ttl.toMillis())),
                familyId);
        return new IssuedRefreshToken(familyId + "." + secret, cookieMaxAge(admin));
    }

    /** family와 회원 목록의 그 항목을 지운다. 로그아웃이 액세스 토큰의 sid로 부른다. */
    public void deleteFamily(String familyId) {
        redis.execute(
                DELETE_FAMILY, List.of(FAMILY_KEY_PREFIX + familyId), MEMBER_KEY_PREFIX, familyId);
    }

    /** 리프레시 쿠키 수명. 액세스 쿠키도 같은 수명을 쓴다(JWT 자체 만료는 15분). */
    public Duration cookieMaxAge(boolean admin) {
        return admin ? properties.adminRefreshAbsoluteTtl() : properties.refreshTokenTtl();
    }

    static String hash(String secret) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String randomSecret() {
        byte[] bytes = new byte[SECRET_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * @param cookieValue {@code {familyId}.{secret}}
     */
    public record IssuedRefreshToken(String cookieValue, Duration cookieMaxAge) {}
}
