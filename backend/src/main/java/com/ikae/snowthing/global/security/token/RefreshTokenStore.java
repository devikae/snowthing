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
import java.util.Locale;
import java.util.Optional;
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
    // IKA-148 앱 family에 매달린 웹뷰 family 목록. 앱 family를 지우면 함께 지운다.
    static final String CHILDREN_KEY_PREFIX = "auth:rt:children:";
    private static final int SECRET_BYTES = 32;

    // family 해시와 회원 목록을 한 번에 쓴다. 한쪽만 남는 상태가 생기지 않게 스크립트로 묶는다.
    // 회원 목록 TTL은 줄이지 않고 이 family TTL보다 짧을 때만 늘린다.
    // IKA-148 ARGV[8] 발급처(web | app | webview), ARGV[9] 부모 family id(웹뷰만), ARGV[10] family 키 접두사.
    // 웹뷰 family는 부모(앱 family)마다 하나만 둔다. 새로 만들 때 그 부모의 이전 웹뷰 family를 지운다(KEYS[3] 부모의 자식 목록).
    private static final RedisScript<Long> STORE =
            RedisScript.of(
                    """
                    if ARGV[9] ~= '' then
                      local kids = redis.call('SMEMBERS', KEYS[3])
                      for _, id in ipairs(kids) do
                        redis.call('DEL', ARGV[10] .. id)
                        redis.call('SREM', KEYS[2], id)
                      end
                      redis.call('DEL', KEYS[3])
                      redis.call('SADD', KEYS[3], ARGV[7])
                      redis.call('PEXPIRE', KEYS[3], ARGV[6])
                    end
                    redis.call('HSET', KEYS[1], 'member', ARGV[1], 'current_hash', ARGV[2],
                      'previous_hash', '', 'rotated_at', '0', 'auth_time', ARGV[3], 'admin', ARGV[4],
                      'created_at', ARGV[5], 'client', ARGV[8], 'parent', ARGV[9])
                    redis.call('PEXPIRE', KEYS[1], ARGV[6])
                    redis.call('SADD', KEYS[2], ARGV[7])
                    local ttl = redis.call('PTTL', KEYS[2])
                    if ttl < tonumber(ARGV[6]) then redis.call('PEXPIRE', KEYS[2], ARGV[6]) end
                    return 1
                    """,
                    Long.class);

    // 앱 family를 지우면 거기 매달린 웹뷰 family도 지운다(IKA-148). ARGV[3] 자식 목록 키 접두사, ARGV[4] family 키 접두사.
    private static final RedisScript<Long> DELETE_FAMILY =
            RedisScript.of(
                    """
                    local member = redis.call('HGET', KEYS[1], 'member')
                    redis.call('DEL', KEYS[1])
                    if member then redis.call('SREM', ARGV[1] .. member, ARGV[2]) end
                    local kids = redis.call('SMEMBERS', ARGV[3] .. ARGV[2])
                    for _, id in ipairs(kids) do
                      local m = redis.call('HGET', ARGV[4] .. id, 'member')
                      redis.call('DEL', ARGV[4] .. id)
                      if m then redis.call('SREM', ARGV[1] .. m, id) end
                    end
                    redis.call('DEL', ARGV[3] .. ARGV[2])
                    return 1
                    """,
                    Long.class);

    // 회원의 family를 모두 지운다(IKA-136 강제 로그아웃). 목록에 없는 family는 없다: 발급 스크립트가 둘을 함께 쓴다.
    private static final RedisScript<Long> DELETE_MEMBER =
            RedisScript.of(
                    """
                    local ids = redis.call('SMEMBERS', KEYS[1])
                    for _, id in ipairs(ids) do redis.call('DEL', ARGV[1] .. id) end
                    redis.call('DEL', KEYS[1])
                    return #ids
                    """,
                    Long.class);

    /*
     * 재발급 회전(IKA-136, 설계 7장). 스크립트가 도는 동안 다른 명령이 끼지 않아 같은 secret으로 동시에 온 재발급 중 하나만 회전한다.
     * 시각은 앱 시계가 아니라 Redis TIME이다(서버가 늘어나도 시계가 하나).
     *
     * KEYS[1] family 키. ARGV: 1 제시한 secret 해시, 2 새 secret 해시, 3 유예(ms), 4 일반 TTL(ms), 5 관리자 유휴(ms),
     * 6 관리자 절대(ms), 7 회원 목록 키 접두사, 8 family 키 접두사, 9 family id,
     * 10 유예 때 다시 회전할지('1', 앱). 이때 그전 현재 값은 alt_hash로 남아 다음 회전에서 현재 값처럼 받는다.
     * 웹뷰 family(IKA-148)는 부모(앱 family)가 없어졌으면 invalid다. 앱 로그아웃, 강제 로그아웃이 웹뷰까지 끊는다.
     * 돌려주는 값: {결과, 회원, 관리자 여부, auth_time, 남은 TTL(ms)}. 결과는 rotated | grace | reused | invalid.
     *
     * 해시 비교는 Lua 문자열 비교라 상수 시간이 아니다. 비교 대상이 256비트 무작위 값의 SHA-256이라 시간 차로 원문을 알아낼 수 없다.
     * 현재도 바로 전도 아닌 secret은 위조와 오래된 토큰을 구분할 수 없어 둘 다 재사용으로 본다(지금 로그인 유지 쿠키와 같은 규칙).
     */
    private static final RedisScript<List> ROTATE =
            RedisScript.of(
                    """
                    local f = redis.call('HMGET', KEYS[1], 'member', 'current_hash', 'previous_hash',
                      'rotated_at', 'admin', 'created_at', 'auth_time', 'alt_hash', 'parent')
                    if not f[1] then return {'invalid'} end
                    if f[9] and f[9] ~= '' and redis.call('EXISTS', ARGV[8] .. f[9]) == 0 then
                      redis.call('DEL', KEYS[1])
                      redis.call('SREM', ARGV[7] .. f[1], ARGV[9])
                      return {'invalid'}
                    end
                    local t = redis.call('TIME')
                    local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
                    local memberKey = ARGV[7] .. f[1]
                    local ttl = tonumber(ARGV[4])
                    if f[5] == '1' then
                      ttl = math.min(tonumber(ARGV[5]), tonumber(f[6]) + tonumber(ARGV[6]) - now)
                    end
                    if ttl <= 0 then
                      redis.call('DEL', KEYS[1])
                      redis.call('SREM', memberKey, ARGV[9])
                      return {'invalid'}
                    end
                    local alt = f[8] and f[8] ~= '' and f[8] == ARGV[1]
                    if f[2] == ARGV[1] or alt then
                      redis.call('HSET', KEYS[1], 'current_hash', ARGV[2], 'previous_hash', ARGV[1],
                        'rotated_at', tostring(now), 'alt_hash', '')
                      redis.call('PEXPIRE', KEYS[1], ttl)
                      if redis.call('PTTL', memberKey) < ttl then redis.call('PEXPIRE', memberKey, ttl) end
                      return {'rotated', f[1], f[5], f[7], tostring(ttl)}
                    end
                    if f[3] ~= '' and f[3] == ARGV[1] and now - tonumber(f[4]) <= tonumber(ARGV[3]) then
                      if ARGV[10] == '1' then
                        -- 앱 재시도: 새 값을 주되 먼저 준 값(늦게 도착했을 수 있음)도 alt로 남겨 둘 다 다음 회전에 쓸 수 있게 한다.
                        -- rotated_at은 처음 회전 시각 그대로라 유예 60초가 재시도로 늘어나지 않는다.
                        redis.call('HSET', KEYS[1], 'current_hash', ARGV[2], 'alt_hash', f[2])
                        redis.call('PEXPIRE', KEYS[1], ttl)
                        if redis.call('PTTL', memberKey) < ttl then redis.call('PEXPIRE', memberKey, ttl) end
                        return {'rotated', f[1], f[5], f[7], tostring(ttl)}
                      end
                      return {'grace', f[1], f[5], f[7], tostring(redis.call('PTTL', KEYS[1]))}
                    end
                    local ids = redis.call('SMEMBERS', memberKey)
                    for _, id in ipairs(ids) do redis.call('DEL', ARGV[8] .. id) end
                    redis.call('DEL', memberKey)
                    redis.call('DEL', KEYS[1])
                    return {'reused', f[1]}
                    """,
                    List.class);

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
        return issue(familyId, publicId, admin, authTime, Client.WEB, null);
    }

    /**
     * @param client 발급처. 앱 웹뷰 로그인은 앱이 받은 family의 토큰만 받는다(IKA-148)
     * @param parentFamilyId 웹뷰 family의 부모(앱 family). 부모가 지워지면 함께 끊긴다. 그 밖은 null
     */
    public IssuedRefreshToken issue(
            String familyId,
            String publicId,
            boolean admin,
            Instant authTime,
            Client client,
            String parentFamilyId) {
        String parent = parentFamilyId == null ? "" : parentFamilyId;
        Instant now = clock.instant();
        String secret = randomSecret();
        Duration ttl = admin ? properties.adminRefreshIdleTtl() : properties.refreshTokenTtl();
        if (admin && ttl.compareTo(properties.adminRefreshAbsoluteTtl()) > 0) {
            ttl = properties.adminRefreshAbsoluteTtl();
        }
        redis.execute(
                STORE,
                List.of(
                        FAMILY_KEY_PREFIX + familyId,
                        MEMBER_KEY_PREFIX + publicId,
                        CHILDREN_KEY_PREFIX + parent),
                publicId,
                hash(secret),
                Long.toString(authTime.getEpochSecond()),
                admin ? "1" : "0",
                Long.toString(now.toEpochMilli()),
                Long.toString(Math.max(1, ttl.toMillis())),
                familyId,
                client.value,
                parent,
                FAMILY_KEY_PREFIX);
        return new IssuedRefreshToken(familyId + "." + secret, cookieMaxAge(admin));
    }

    /** 살아 있는 family의 회원과 발급처. 로그아웃, 강제 로그아웃, 만료면 빈 값이다. Redis 오류는 그대로 던진다. */
    public Optional<FamilyInfo> family(String familyId) {
        if (familyId == null || familyId.isBlank()) {
            return Optional.empty();
        }
        List<Object> fields =
                redis.opsForHash()
                        .multiGet(FAMILY_KEY_PREFIX + familyId, List.of("member", "client"));
        if (fields == null || fields.get(0) == null) {
            return Optional.empty();
        }
        return Optional.of(
                new FamilyInfo(String.valueOf(fields.get(0)), Client.from(fields.get(1))));
    }

    /** family와 회원 목록의 그 항목을 지운다. 로그아웃이 액세스 토큰의 sid로 부른다. */
    public void deleteFamily(String familyId) {
        redis.execute(
                DELETE_FAMILY,
                List.of(FAMILY_KEY_PREFIX + familyId),
                MEMBER_KEY_PREFIX,
                familyId,
                CHILDREN_KEY_PREFIX,
                FAMILY_KEY_PREFIX);
    }

    /** 회원의 리프레시 family를 모두 지운다(강제 로그아웃). Redis 오류는 그대로 던진다. */
    public void deleteAllForMember(String publicId) {
        redis.execute(DELETE_MEMBER, List.of(MEMBER_KEY_PREFIX + publicId), FAMILY_KEY_PREFIX);
    }

    /**
     * 쿠키 값으로 재발급한다. 형식이 틀리면 Redis를 부르지 않고 invalid다. Redis 오류는 그대로 던진다.
     *
     * <ul>
     *   <li>rotated: 지금 secret이 맞다. 새 secret으로 바꾸고 TTL을 다시 건다(일반 30일 슬라이딩, 관리자 유휴 60분과 절대 8시간).
     *   <li>grace: 바로 전 secret이 회전 뒤 60초 안에 왔다. 다른 탭이 먼저 회전한 경우다. 회전하지 않고 새 액세스만 내린다.
     *   <li>reused: 그 밖의 secret. 탈취로 보고 그 회원의 family를 모두 지웠다.
     *   <li>invalid: family가 없거나(로그아웃, 만료, 강제 로그아웃) 관리자 절대 수명이 지났다.
     * </ul>
     */
    public RotationResult rotate(String cookieValue) {
        return rotate(cookieValue, false);
    }

    /**
     * @param reissueOnGrace 앱(IKA-148)용. 직전 값이 유예 60초 안에 다시 오면 회전 응답을 잃어버린 재시도로 보고 새 secret으로 다시
     *     회전한다. 잃어버린 값은 앱에 닿지 않았으므로 무효가 된다. 웹은 여러 탭이 동시에 재발급하므로 false(유예 응답)다
     */
    public RotationResult rotate(String cookieValue, boolean reissueOnGrace) {
        int dot = cookieValue == null ? -1 : cookieValue.indexOf('.');
        if (dot <= 0 || dot == cookieValue.length() - 1) {
            return RotationResult.invalid();
        }
        String familyId = cookieValue.substring(0, dot);
        String secret = cookieValue.substring(dot + 1);
        String newSecret = randomSecret();
        List<?> raw =
                redis.execute(
                        ROTATE,
                        List.of(FAMILY_KEY_PREFIX + familyId),
                        hash(secret),
                        hash(newSecret),
                        Long.toString(properties.refreshGracePeriod().toMillis()),
                        Long.toString(properties.refreshTokenTtl().toMillis()),
                        Long.toString(properties.adminRefreshIdleTtl().toMillis()),
                        Long.toString(properties.adminRefreshAbsoluteTtl().toMillis()),
                        MEMBER_KEY_PREFIX,
                        FAMILY_KEY_PREFIX,
                        familyId,
                        reissueOnGrace ? "1" : "0");
        if (raw == null || raw.isEmpty()) {
            return RotationResult.invalid();
        }
        RotationOutcome outcome =
                RotationOutcome.valueOf(text(raw.get(0)).toUpperCase(Locale.ROOT));
        return switch (outcome) {
            case INVALID -> RotationResult.invalid();
            case REUSED ->
                    new RotationResult(
                            outcome, familyId, text(raw.get(1)), false, null, null, null);
            case ROTATED, GRACE -> {
                boolean admin = "1".equals(text(raw.get(2)));
                Instant authTime = Instant.ofEpochSecond(Long.parseLong(text(raw.get(3))));
                Duration remaining = Duration.ofMillis(Long.parseLong(text(raw.get(4))));
                String newCookie =
                        outcome == RotationOutcome.ROTATED ? familyId + "." + newSecret : null;
                yield new RotationResult(
                        outcome, familyId, text(raw.get(1)), admin, authTime, newCookie, remaining);
            }
        };
    }

    private static String text(Object value) {
        return value instanceof byte[] bytes
                ? new String(bytes, StandardCharsets.UTF_8)
                : String.valueOf(value);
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

    /** family 발급처(IKA-148). 이 값이 없던 이전 family는 WEB이다. */
    public enum Client {
        WEB("web"),
        APP("app"),
        WEBVIEW("webview");

        private final String value;

        Client(String value) {
            this.value = value;
        }

        static Client from(Object stored) {
            for (Client client : values()) {
                if (client.value.equals(stored)) {
                    return client;
                }
            }
            return WEB;
        }
    }

    public record FamilyInfo(String publicId, Client client) {}

    public enum RotationOutcome {
        ROTATED,
        GRACE,
        REUSED,
        INVALID
    }

    /**
     * @param newCookieValue rotated일 때만 있다. grace는 리프레시 쿠키를 바꾸지 않는다
     * @param remaining family의 남은 수명. 쿠키 Max-Age로 쓴다
     */
    public record RotationResult(
            RotationOutcome outcome,
            String familyId,
            String publicId,
            boolean admin,
            Instant authTime,
            String newCookieValue,
            Duration remaining) {

        static RotationResult invalid() {
            return new RotationResult(RotationOutcome.INVALID, null, null, false, null, null, null);
        }
    }
}
