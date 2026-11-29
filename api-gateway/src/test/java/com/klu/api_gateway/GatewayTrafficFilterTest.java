package com.klu.api_gateway;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.server.WebHandler;

import reactor.core.publisher.Mono;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GatewayTrafficFilterTest {
    private RedisRateLimiter rateLimiter;
    private DailyQuotaService quotaService;
    private GatewayTrafficFilter filter;

    @BeforeEach
    void setUp() {
        rateLimiter = mock(RedisRateLimiter.class);
        quotaService = mock(DailyQuotaService.class);
        filter = new GatewayTrafficFilter(rateLimiter, quotaService);
        when(rateLimiter.isAllowed(anyString(), anyString()))
                .thenReturn(Mono.just(new RateLimiter.Response(true, Map.of(
                        RedisRateLimiter.REMAINING_HEADER, "4"))));
        when(quotaService.consume(anyString(), nullable(String.class)))
                .thenReturn(Mono.just(new QuotaDecision(
                        true,
                        20,
                        19,
                        Instant.parse("2026-07-13T00:00:00Z"))));
    }

    @Test
    void forwardsRequestsWithinBothLimitsAndUsesHashedUserIdentity() {
        client("candidate@example.com", "CANDIDATE").get().uri("/api/recruitment/health")
                .exchange()
                .expectStatus().isNoContent()
                .expectHeader().valueEquals("X-RateLimit-Remaining", "4")
                .expectHeader().valueEquals("X-Quota-Limit", "20")
                .expectHeader().valueEquals("X-Quota-Remaining", "19");

        verify(rateLimiter).isAllowed("talentsync-api", digest("user:candidate@example.com"));
        verify(quotaService).consume("user:candidate@example.com", "CANDIDATE");
    }

    @Test
    void assignsIndependentRateLimitKeysToDifferentUsers() {
        client("first@example.com", "CANDIDATE").get().uri("/api/recruitment/health").exchange();
        client("second@example.com", "CANDIDATE").get().uri("/api/recruitment/health").exchange();

        var keys = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(rateLimiter, org.mockito.Mockito.times(2)).isAllowed(
                org.mockito.ArgumentMatchers.eq("talentsync-api"),
                keys.capture());
        org.assertj.core.api.Assertions.assertThat(keys.getAllValues()).doesNotHaveDuplicates();
    }

    @Test
    void returns429WhenTheRateLimitIsExceeded() {
        when(rateLimiter.isAllowed(anyString(), anyString()))
                .thenReturn(Mono.just(new RateLimiter.Response(false, Map.of(
                        RedisRateLimiter.REMAINING_HEADER, "0"))));

        client("candidate@example.com", "CANDIDATE").get().uri("/api/recruitment/health")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS)
                .expectHeader().valueEquals("X-RateLimit-Remaining", "0")
                .expectHeader().valueEquals("Retry-After", "1")
                .expectBody().json("{\"error\":\"rate_limit_exceeded\"}");

        verifyNoInteractions(quotaService);
    }

    @Test
    void returns429WhenDailyQuotaIsExhausted() {
        when(quotaService.consume(anyString(), nullable(String.class)))
                .thenReturn(Mono.just(new QuotaDecision(
                        false,
                        20,
                        0,
                        Instant.parse("2026-07-13T00:00:00Z"))));

        client("candidate@example.com", "CANDIDATE").get().uri("/api/recruitment/health")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS)
                .expectHeader().valueEquals("X-Quota-Limit", "20")
                .expectHeader().valueEquals("X-Quota-Remaining", "0")
                .expectBody().json("{\"error\":\"daily_quota_exceeded\"}");
    }

    @Test
    void usesAnIpKeyForPublicRequestsWithoutTrustingClientIdentityHeaders() {
        client(null, null).get().uri("/api/jobs")
                .header("X-User-Identity", "forged-user")
                .exchange()
                .expectStatus().isNoContent();

        var identity = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(quotaService).consume(identity.capture(), nullable(String.class));
        org.assertj.core.api.Assertions.assertThat(identity.getValue()).startsWith("ip:");
    }

    @Test
    void rejectsRequestsWhenRedisIsUnavailableInsteadOfFallingBackToMemory() {
        when(rateLimiter.isAllowed(anyString(), anyString()))
                .thenReturn(Mono.error(new IllegalStateException("Redis unavailable")));

        client("candidate@example.com", "CANDIDATE").get().uri("/api/recruitment/health")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectBody().json("{\"error\":\"traffic_control_unavailable\"}");

        verifyNoInteractions(quotaService);
    }

    @Test
    void corsPreflightDoesNotConsumeRateOrQuota() {
        CorsWebFilter corsFilter = new CorsConfig().corsWebFilter();
        WebHandler handler = exchange -> corsFilter.filter(exchange, corsExchange ->
                filter.filter(corsExchange, gatewayExchange -> {
                    gatewayExchange.getResponse().setStatusCode(HttpStatus.NO_CONTENT);
                    return gatewayExchange.getResponse().setComplete();
                }));

        WebTestClient.bindToWebHandler(handler).build()
                .options().uri(URI.create("http://gateway.test/api/applications"))
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.OK);

        verifyNoInteractions(rateLimiter, quotaService);
    }

    @Test
    void corsExposesTrafficControlHeadersOnActualResponses() {
        CorsWebFilter corsFilter = new CorsConfig().corsWebFilter();
        WebHandler handler = exchange -> corsFilter.filter(exchange, corsExchange ->
                filter.filter(corsExchange, gatewayExchange -> {
                    gatewayExchange.getResponse().setStatusCode(HttpStatus.NO_CONTENT);
                    return gatewayExchange.getResponse().setComplete();
                }));

        WebTestClient.bindToWebHandler(handler).build()
                .get().uri(URI.create("http://gateway.test/api/jobs"))
                .header("Origin", "http://localhost:5173")
                .exchange()
                .expectStatus().isNoContent()
                .expectHeader().value("Access-Control-Expose-Headers", value ->
                        org.assertj.core.api.Assertions.assertThat(value).contains("X-Quota-Remaining"));
    }

    private WebTestClient client(String subject, String role) {
        WebHandler handler = exchange -> {
            if (subject != null) {
                exchange.getAttributes().put(JwtGatewayFilter.USER_ID_ATTRIBUTE, subject);
                exchange.getAttributes().put(JwtGatewayFilter.USER_ROLE_ATTRIBUTE, role);
            }
            return filter.filter(exchange, chain -> {
                chain.getResponse().setStatusCode(HttpStatus.NO_CONTENT);
                return chain.getResponse().setComplete();
            });
        };
        return WebTestClient.bindToWebHandler(handler).build();
    }

    private String digest(String value) {
        return IdentityDigest.sha256(value);
    }
}
