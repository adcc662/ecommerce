package com.example.ecommerce.security;

import org.springframework.data.redis.core.script.RedisScript;

/** Lua scripts shared by the Redis-backed limiters and token stores. */
final class RedisScripts {

    /** Increments a counter and starts its window on the first hit, atomically. ARGV[1] is the window in ms. */
    static final RedisScript<Long> INCREMENT = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private RedisScripts() {
    }
}
