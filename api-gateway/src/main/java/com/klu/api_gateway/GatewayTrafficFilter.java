package com.klu.api_gateway;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

@Component
class GatewayTrafficFilter implements GlobalFilter, Ordered {
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayTrafficFilter.class);
    private static final String LIMITER_ROUTE_ID = "talentsync-api";

    private final RedisRateLimiter rateLimiter;
    private final DailyQuotaService quotaService;

    GatewayTrafficFilter(RedisRateLimiter rateLimiter, DailyQuotaService quotaService) {
        this.rateLimiter = rateLimiter;
        this.quotaService = quotaService;
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (exchange.getRequest().getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }

        String subject = exchange.getAttribute(JwtGatewayFilter.USER_ID_ATTRIBUTE);
        String role = exchange.getAttribute(JwtGatewayFilter.USER_ROLE_ATTRIBUTE);
        boolean authenticated = subject != null && !subject.isBlank() && role != null && !role.isBlank();
        String identity = authenticated
                ? "user:" + subject.trim().toLowerCase(Locale.ROOT)
                : "ip:" + clientAddress(exchange);
        String rateLimitKey = IdentityDigest.sha256(identity);
        String quotaRole = authenticated ? role : null;

        return capture(() -> rateLimiter.isAllowed(LIMITER_ROUTE_ID, rateLimitKey))
                .flatMap(rateResult -> {
                    if (rateResult.error() != null) {
                        return unavailable(exchange, rateResult.error());
                    }
                    RateLimiter.Response rate = rateResult.value();
                    rate.getHeaders().forEach(exchange.getResponse().getHeaders()::set);
                    if (!rate.isAllowed()) {
                        exchange.getResponse().getHeaders().set("Retry-After", "1");
                        return error(exchange, HttpStatus.TOO_MANY_REQUESTS, "rate_limit_exceeded");
                    }

                    return capture(() -> quotaService.consume(identity, quotaRole))
                            .flatMap(quotaResult -> {
                                if (quotaResult.error() != null) {
                                    return unavailable(exchange, quotaResult.error());
                                }
                                QuotaDecision quota = quotaResult.value();
                                addQuotaHeaders(exchange, quota);
                                if (!quota.allowed()) {
                                    long retryAfter = Math.max(
                                            1,
                                            Duration.between(Instant.now(), quota.resetAt()).getSeconds());
                                    exchange.getResponse().getHeaders()
                                            .set("Retry-After", Long.toString(retryAfter));
                                    return error(exchange, HttpStatus.TOO_MANY_REQUESTS, "daily_quota_exceeded");
                                }
                                return chain.filter(exchange);
                            });
                });
    }

    private <T> Mono<CheckResult<T>> capture(Supplier<Mono<T>> operation) {
        return Mono.defer(operation)
                .map(value -> new CheckResult<>(value, null))
                .onErrorResume(error -> Mono.just(new CheckResult<>(null, error)));
    }

    private void addQuotaHeaders(ServerWebExchange exchange, QuotaDecision quota) {
        exchange.getResponse().getHeaders().set("X-Quota-Limit", Long.toString(quota.limit()));
        exchange.getResponse().getHeaders().set("X-Quota-Remaining", Long.toString(quota.remaining()));
        exchange.getResponse().getHeaders().set("X-Quota-Reset", Long.toString(quota.resetAt().getEpochSecond()));
    }

    private String clientAddress(ServerWebExchange exchange) {
        InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
        if (remoteAddress == null) {
            return "unknown";
        }
        return remoteAddress.getAddress() == null
                ? remoteAddress.getHostString()
                : remoteAddress.getAddress().getHostAddress();
    }

    private Mono<Void> unavailable(ServerWebExchange exchange, Throwable cause) {
        LOGGER.error("Gateway traffic controls are unavailable; rejecting request", cause);
        return error(exchange, HttpStatus.SERVICE_UNAVAILABLE, "traffic_control_unavailable");
    }

    private Mono<Void> error(ServerWebExchange exchange, HttpStatus status, String code) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = ("{\"error\":\"" + code + "\"}").getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private record CheckResult<T>(T value, Throwable error) {
    }
}
