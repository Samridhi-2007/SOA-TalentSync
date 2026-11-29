package com.klu.api_gateway;

import java.time.Instant;
import java.util.List;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

@Component
class RedisQuotaCounter implements QuotaCounter {
    private static final String COUNTER_SCRIPT = """
            local current = redis.call('GET', KEYS[1])
            if current and tonumber(current) >= tonumber(ARGV[1]) then
                return -1
            end
            local updated = redis.call('INCR', KEYS[1])
            if updated == 1 then
                redis.call('EXPIREAT', KEYS[1], ARGV[2])
            end
            return tonumber(ARGV[1]) - updated
            """;

    private static final RedisScript<Long> SCRIPT = new DefaultRedisScript<>(COUNTER_SCRIPT, Long.class);

    private final ReactiveStringRedisTemplate redis;

    RedisQuotaCounter(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Mono<Long> consume(String key, long limit, Instant expiresAt) {
        return redis.execute(
                        SCRIPT,
                        List.of(key),
                        Long.toString(limit),
                        Long.toString(expiresAt.getEpochSecond()))
                .single();
    }
}
