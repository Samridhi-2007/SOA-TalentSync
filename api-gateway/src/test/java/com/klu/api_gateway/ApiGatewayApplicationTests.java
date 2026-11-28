package com.klu.api_gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class ApiGatewayApplicationTests {
    private static final String SECRET = "talentsync-simple-secret-key-change-this-in-production";
    private final JwtGatewayFilter filter = new JwtGatewayFilter(SECRET);

    @Test
    void publicRegistrationRequestPassesWithoutToken() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/auth/register").build());
        AtomicBoolean forwarded = new AtomicBoolean(false);

        filter.filter(exchange, chain(forwarded)).block();

        assertThat(forwarded).isTrue();
    }

    @Test
    void protectedRequestWithoutTokenReturnsUnauthorized() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/admin/users").build());
        AtomicBoolean forwarded = new AtomicBoolean(false);

        filter.filter(exchange, chain(forwarded)).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(forwarded).isFalse();
    }

    @Test
    void validTokenWithWrongRoleReturnsForbidden() {
        String token = Jwts.builder()
                .subject("candidate@example.com")
                .claim("role", "JOB_SEEKER")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        var request = MockServerHttpRequest.get("/api/admin/users")
                .header("Authorization", "Bearer " + token)
                .build();
        var exchange = MockServerWebExchange.from(request);
        AtomicBoolean forwarded = new AtomicBoolean(false);

        filter.filter(exchange, chain(forwarded)).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(forwarded).isFalse();
    }

    private GatewayFilterChain chain(AtomicBoolean forwarded) {
        return exchange -> {
            forwarded.set(true);
            return Mono.empty();
        };
    }
}
