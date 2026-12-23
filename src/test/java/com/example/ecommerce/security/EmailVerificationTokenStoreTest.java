package com.example.ecommerce.security;

import com.example.ecommerce.IntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EmailVerificationTokenStoreTest extends IntegrationTest {

    private static StringRedisTemplate redis;

    private final String prefix = "test:email-verify:" + UUID.randomUUID() + ":";
    private final EmailVerificationTokenStore store =
            new EmailVerificationTokenStore(redis, EmailVerificationTokenStore.TOKEN_TTL, prefix);

    @BeforeAll
    static void connect(@Autowired StringRedisTemplate template) {
        redis = template;
    }

    @AfterEach
    void cleanUp() {
        Set<String> keys = redis.keys(prefix + "*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    @Test
    void issuedTokenResolvesToItsUser() {
        String token = store.issue(42L);

        assertThat(token).hasSizeGreaterThanOrEqualTo(43);
        assertThat(store.consume(token)).contains(42L);
    }

    @Test
    void tokenWorksOnlyOnce() {
        String token = store.issue(42L);
        store.consume(token);

        assertThat(store.consume(token)).isEmpty();
    }

    @Test
    void newTokenInvalidatesThePreviousOne() {
        String first = store.issue(42L);
        String second = store.issue(42L);

        assertThat(store.consume(first)).isEmpty();
        assertThat(store.consume(second)).contains(42L);
    }

    @Test
    void unknownTokenIsRejected() {
        assertThat(store.consume("not-a-real-token")).isEmpty();
        assertThat(store.consume(null)).isEmpty();
    }

    @Test
    void expiredTokenIsRejected() throws InterruptedException {
        EmailVerificationTokenStore shortLived = new EmailVerificationTokenStore(redis, Duration.ofMillis(50), prefix);
        String token = shortLived.issue(42L);

        Thread.sleep(150);

        assertThat(shortLived.consume(token)).isEmpty();
    }

    @Test
    void tokensLastTwentyFourHours() {
        store.issue(42L);

        assertThat(redis.getExpire(prefix + "user:42")).isBetween(86_390L, 86_400L);
    }

    @Test
    void redisHoldsNoPlainToken() {
        String token = store.issue(42L);

        assertThat(redis.keys(prefix + "*")).noneMatch(key -> key.contains(token));
    }

    @Test
    void requestsArePerEmailLimitedCaseInsensitively() {
        for (int i = 0; i < EmailVerificationTokenStore.MAX_REQUESTS_PER_EMAIL; i++) {
            assertThat(store.allowRequest("a@example.com")).isTrue();
        }

        assertThat(store.allowRequest("A@Example.com")).isFalse();
        assertThat(store.allowRequest("b@example.com")).isTrue();
    }
}
