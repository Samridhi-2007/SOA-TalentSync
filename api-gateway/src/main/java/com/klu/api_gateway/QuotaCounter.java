package com.klu.api_gateway;

import java.time.Instant;

import reactor.core.publisher.Mono;

interface QuotaCounter {
    Mono<Long> consume(String key, long limit, Instant expiresAt);
}
