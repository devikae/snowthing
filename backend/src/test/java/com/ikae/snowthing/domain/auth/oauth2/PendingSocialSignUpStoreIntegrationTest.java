package com.ikae.snowthing.domain.auth.oauth2;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.ikae.snowthing.domain.member.entity.SocialProvider;

/**
 * 소셜 가입 대기 저장소(IKA-138). 실제 Redis를 쓴다. 로컬은 docker compose --profile redis up -d, CI는 워크플로의 redis
 * 서비스다.
 */
@SpringBootTest
class PendingSocialSignUpStoreIntegrationTest {

    private static final OAuthUserProfile PROFILE =
            new OAuthUserProfile(
                    SocialProvider.KAKAO, "kakao-9", "pending@kakao.com", true, "대기보더");

    @Autowired private PendingSocialSignUpStore store;
    @Autowired private StringRedisTemplate redis;

    @AfterEach
    void tearDown() {
        Set<String> keys = redis.keys(PendingSocialSignUpStore.KEY_PREFIX + "*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    private Cookie save() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        store.save(response, PROFILE, "/carpool");
        return response.getCookie(PendingSocialSignUpStore.COOKIE_NAME);
    }

    private static MockHttpServletRequest requestWith(Cookie cookie) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(cookie);
        return request;
    }

    @Test
    @DisplayName("쿠키에는 무작위 id만 있고 프로필은 Redis에 10분 TTL로 있다. 이메일은 쿠키에 없다")
    void save_CookieHoldsOnlyId() {
        Cookie cookie = save();

        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/api/v1/auth/oauth2");
        assertThat(cookie.getMaxAge()).isEqualTo(600);
        assertThat(cookie.getValue()).doesNotContain("pending", "kakao");
        String key = PendingSocialSignUpStore.KEY_PREFIX + cookie.getValue();
        assertThat(redis.getExpire(key)).isBetween(590L, 600L);
        assertThat(store.peek(requestWith(cookie)))
                .get()
                .extracting(PendingSocialSignUp::toProfile)
                .isEqualTo(PROFILE);
    }

    @Test
    @DisplayName("가입 완료는 한 번만 꺼낸다. 두 번째는 비어 있다")
    void consume_OnlyOnce() {
        Cookie cookie = save();

        Optional<PendingSocialSignUpStore.Consumed> first = store.consume(requestWith(cookie));
        Optional<PendingSocialSignUpStore.Consumed> second = store.consume(requestWith(cookie));

        assertThat(first).isPresent();
        assertThat(first.get().pending().returnUrl()).isEqualTo("/carpool");
        assertThat(second).isEmpty();
    }

    @Test
    @DisplayName("같은 id로 동시에 두 번 꺼내면 하나만 받는다")
    void consume_Concurrent_OnlyOne() throws Exception {
        Cookie cookie = save();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> task =
                () -> {
                    start.await();
                    return store.consume(requestWith(cookie)).isPresent();
                };
        try {
            Future<Boolean> a = pool.submit(task);
            Future<Boolean> b = pool.submit(task);
            start.countDown();
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("모르는 id(위조)와 만료된 id는 비어 있다")
    void forgedOrExpired_Empty() {
        assertThat(
                        store.consume(
                                requestWith(
                                        new Cookie(
                                                PendingSocialSignUpStore.COOKIE_NAME, "forged"))))
                .isEmpty();
        Cookie cookie = save();
        redis.delete(PendingSocialSignUpStore.KEY_PREFIX + cookie.getValue());

        assertThat(store.peek(requestWith(cookie))).isEmpty();
        assertThat(store.consume(requestWith(cookie))).isEmpty();
    }

    @Test
    @DisplayName("꺼낸 뒤 가입이 실패하면 남은 시간만큼 되돌려 놓아 다시 쓸 수 있다")
    void restore_PutsBackWithRemainingTtl() {
        Cookie cookie = save();
        PendingSocialSignUpStore.Consumed consumed =
                store.consume(requestWith(cookie)).orElseThrow();

        store.restore(consumed);

        String key = PendingSocialSignUpStore.KEY_PREFIX + cookie.getValue();
        assertThat(redis.getExpire(key)).isBetween(Duration.ofMinutes(9).toSeconds(), 600L);
        assertThat(store.consume(requestWith(cookie))).isPresent();
    }
}
