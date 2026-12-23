package com.example.ecommerce.security;

import com.example.ecommerce.config.RegistrationProperties;
import com.example.ecommerce.exception.TooManyRequestsException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Limits registrations per client IP within a fixed window, so accounts cannot be created in bulk.
 * Counters live in Redis. Like the login limiter it fails open: if Redis is unreachable
 * registration keeps working and a warning is logged.
 */
@Slf4j
@Component
public class RegistrationAttemptLimiter {

    static final Duration WINDOW = Duration.ofHours(1);
    private static final String KEY_PREFIX = "register:";

    private final StringRedisTemplate redis;
    private final int maxPerIp;
    private final Duration window;
    private final String keyPrefix;

    @Autowired
    public RegistrationAttemptLimiter(StringRedisTemplate redis, RegistrationProperties properties) {
        this(redis, properties.maxPerIpPerHour(), WINDOW, KEY_PREFIX);
    }

    RegistrationAttemptLimiter(StringRedisTemplate redis, int maxPerIp, Duration window, String keyPrefix) {
        this.redis = redis;
        this.maxPerIp = maxPerIp;
        this.window = window;
        this.keyPrefix = keyPrefix;
    }

    /** Counts this attempt and rejects it once the address is over the limit for the current window. */
    public void recordAttempt(String clientIp) {
        String key = keyPrefix + "ip:" + clientIp;
        long retryAfter;
        try {
            Long count = redis.execute(RedisScripts.INCREMENT, List.of(key), Long.toString(window.toMillis()));
            if (count == null || count <= maxPerIp) {
                return;
            }
            Long ttlMillis = redis.getExpire(key, TimeUnit.MILLISECONDS);
            retryAfter = ttlMillis == null || ttlMillis <= 0 ? 1 : (ttlMillis + 999) / 1000;
        } catch (DataAccessException ex) {
            log.warn("Registration rate limiter unavailable, allowing attempt: {}", ex.getMessage());
            return;
        }
        throw new TooManyRequestsException("Too many registrations from this address. Try again later.", retryAfter);
    }
}
