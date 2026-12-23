package com.example.ecommerce.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Single-use email verification tokens; see {@link SingleUseTokenStore}. The limit applies to resends. */
@Component
public class EmailVerificationTokenStore extends SingleUseTokenStore {

    static final Duration TOKEN_TTL = Duration.ofHours(24);
    static final int MAX_REQUESTS_PER_EMAIL = 3;
    static final Duration REQUEST_WINDOW = Duration.ofMinutes(15);
    private static final String KEY_PREFIX = "email-verify:";

    @Autowired
    public EmailVerificationTokenStore(StringRedisTemplate redis) {
        this(redis, TOKEN_TTL, KEY_PREFIX);
    }

    EmailVerificationTokenStore(StringRedisTemplate redis, Duration tokenTtl, String keyPrefix) {
        super(redis, tokenTtl, keyPrefix, MAX_REQUESTS_PER_EMAIL, REQUEST_WINDOW);
    }
}
