package com.example.ecommerce.security;

import com.example.ecommerce.IntegrationTest;
import com.example.ecommerce.exception.TooManyRequestsException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistrationAttemptLimiterTest extends IntegrationTest {

    private static StringRedisTemplate redis;

    private final String prefix = "test:register:" + UUID.randomUUID() + ":";
    private final RegistrationAttemptLimiter limiter =
            new RegistrationAttemptLimiter(redis, 2, RegistrationAttemptLimiter.WINDOW, prefix);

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
    void attemptsOverTheLimitAreRejectedUntilTheWindowEnds() {
        limiter.recordAttempt("1.1.1.1");
        limiter.recordAttempt("1.1.1.1");

        assertThatThrownBy(() -> limiter.recordAttempt("1.1.1.1"))
                .isInstanceOfSatisfying(TooManyRequestsException.class, ex -> {
                    assertThat(ex).hasMessage("Too many registrations from this address. Try again later.");
                    assertThat(ex.getRetryAfterSeconds()).isBetween(3590L, 3600L);
                });
        assertThatCode(() -> limiter.recordAttempt("2.2.2.2")).doesNotThrowAnyException();
    }

    @Test
    void theCountStartsOverAfterTheWindow() throws InterruptedException {
        RegistrationAttemptLimiter shortLived =
                new RegistrationAttemptLimiter(redis, 1, Duration.ofMillis(100), prefix);
        shortLived.recordAttempt("1.1.1.1");

        Thread.sleep(250);

        assertThatCode(() -> shortLived.recordAttempt("1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void registrationStaysOpenWhenRedisIsDown() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", 1),
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(500)).build());
        factory.afterPropertiesSet();
        factory.start();
        try {
            RegistrationAttemptLimiter unreachable = new RegistrationAttemptLimiter(
                    new StringRedisTemplate(factory), 1, RegistrationAttemptLimiter.WINDOW, prefix);

            assertThatCode(() -> unreachable.recordAttempt("1.1.1.1")).doesNotThrowAnyException();
            assertThatCode(() -> unreachable.recordAttempt("1.1.1.1")).doesNotThrowAnyException();
        } finally {
            factory.destroy();
        }
    }
}
