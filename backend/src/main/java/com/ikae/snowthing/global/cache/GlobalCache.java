package com.ikae.snowthing.global.cache;

import java.time.Duration;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 서버 여러 대가 같이 보는 캐시 (IKA-231). 값을 어디에 둘지는 {@code snowthing.cache.store}(local|redis, 기본 local)로
 * 고른다.
 *
 * <p>local이면 지금처럼 서버 메모리(Caffeine)에 둔다. redis면 레디스에 JSON으로 두고, 레디스가 실패하면 잠시 서버 메모리로 넘어간다. 캐시는 잃어도
 * 원본(DB, 외부 API)에서 다시 만들 수 있는 값만 둔다.
 *
 * <p>값은 JSON으로 오가므로 record처럼 필드만으로 다시 만들 수 있는 타입이어야 한다. local 모드에서는 같은 객체를 그대로 돌려주므로 바뀌지 않는 값만 넣는다.
 */
public interface GlobalCache {

    /** 없거나 만료됐으면 null. */
    <T> T get(String key, Class<T> type);

    void put(String key, Object value, Duration ttl);

    /** 지금 저장소와 서버 메모리 양쪽에서 지운다. 트랜잭션 안에서 부를 때는 커밋 뒤에 부른다. */
    void evict(String key);

    /**
     * 있으면 돌려주고, 없으면 loader로 만들어 넣은 뒤 돌려준다. loader가 null을 돌려주면 넣지 않는다. 같은 키를 여러 서버가 동시에 만들 수 있다(마지막
     * 값이 남는다).
     */
    default <T> T getOrLoad(String key, Class<T> type, Duration ttl, Supplier<T> loader) {
        T cached = get(key, type);
        if (cached != null) {
            return cached;
        }
        T loaded = loader.get();
        if (loaded != null) {
            put(key, loaded, ttl);
        }
        return loaded;
    }

    enum Store {
        LOCAL,
        REDIS;

        public static Store parse(String value) {
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new IllegalStateException(
                        "snowthing.cache.store must be local or redis: " + value);
            }
        }
    }
}
