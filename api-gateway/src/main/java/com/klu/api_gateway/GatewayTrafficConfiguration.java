package com.klu.api_gateway;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class GatewayTrafficConfiguration {
    @Bean
    RedisRateLimiter redisRateLimiter(
            @Value("${talentsync.gateway.rate-limit.replenish-rate:10}") int replenishRate,
            @Value("${talentsync.gateway.rate-limit.burst-capacity:20}") long burstCapacity) {
        if (replenishRate < 1 || burstCapacity < 1) {
            throw new IllegalArgumentException("Rate limit values must be positive");
        }
        return new RedisRateLimiter(replenishRate, burstCapacity);
    }

    @Bean
    Clock gatewayClock() {
        return Clock.systemUTC();
    }
}
