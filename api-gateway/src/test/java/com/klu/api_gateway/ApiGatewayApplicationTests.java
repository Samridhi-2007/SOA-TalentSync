package com.klu.api_gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.server.WebHandler;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ApiGatewayApplicationTests {
    private static final String SECRET = "talentsync-simple-secret-key-change-this-in-production";

    private WebTestClient webClient;
    private AtomicReference<String> forwardedUserId;

    @BeforeEach
    void setUp() {
        forwardedUserId = new AtomicReference<>();
        JwtGatewayFilter gatewayFilter = new JwtGatewayFilter(SECRET);
        CorsWebFilter corsFilter = new CorsConfig().corsWebFilter();
        WebHandler handler = exchange -> corsFilter.filter(exchange, corsExchange ->
                gatewayFilter.filter(corsExchange, gatewayExchange -> {
                    forwardedUserId.set(gatewayExchange.getAttribute(JwtGatewayFilter.USER_ID_ATTRIBUTE));
                    gatewayExchange.getResponse().setStatusCode(HttpStatus.NO_CONTENT);
                    return gatewayExchange.getResponse().setComplete();
                })
        );
        webClient = WebTestClient.bindToWebHandler(handler).build();
    }

    @Test
    void permitsConfiguredPublicRoutes() {
        webClient.post().uri("/api/auth/register").exchange().expectStatus().isNoContent();
        webClient.post().uri("/api/auth/login").exchange().expectStatus().isNoContent();
        webClient.post().uri("/api/auth/verify-email").exchange().expectStatus().isNoContent();
        webClient.post().uri("/api/auth/resend-otp").exchange().expectStatus().isNoContent();
        webClient.get().uri("/api/auth/health").exchange().expectStatus().isNoContent();
        webClient.get().uri("/api/jobs").exchange().expectStatus().isNoContent();
        webClient.get().uri("/api/jobs/42").exchange().expectStatus().isNoContent();
        webClient.get().uri("/api/recruitment/pipeline").exchange().expectStatus().isNoContent();
    }

    @Test
    void usesAVerifiedOptionalJwtIdentityOnPublicRoutes() {
        webClient.get().uri("/api/jobs")
                .header("Authorization", "Bearer " + token("CANDIDATE"))
                .exchange()
                .expectStatus().isNoContent();

        assertThat(forwardedUserId.get()).isEqualTo("member@example.com");
    }

    @Test
    void protectedRouteRequiresBearerToken() {
        webClient.get().uri("/api/applications").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void protectedRouteRejectsInvalidJwt() {
        webClient.get().uri("/api/applications")
                .header("Authorization", "Bearer invalid-token")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void protectedRouteRejectsJwtWithoutAnIdentitySubject() {
        String token = Jwts.builder()
                .claim("role", "RECRUITER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        webClient.get().uri("/api/applications")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void candidatesCanSubmitAndRetrieveTheirApplications() {
        for (String role : List.of("JOB_SEEKER", "CANDIDATE")) {
            request(HttpMethod.POST, "/api/applications", role)
                    .expectStatus().isNoContent();
            request(HttpMethod.GET, "/api/applications/candidate/candidate%40example.com", role)
                    .expectStatus().isNoContent();
        }
    }

    @Test
    void authenticatedRolesCanAccessExistingHealthAndApplicationPipelineRoutes() {
        for (String role : List.of("JOB_SEEKER", "CANDIDATE", "RECRUITER", "ADMIN")) {
            request(HttpMethod.GET, "/api/recruitment/health", role)
                    .expectStatus().isNoContent();
            request(HttpMethod.GET, "/api/applications/pipeline", role)
                    .expectStatus().isNoContent();
        }
    }

    @Test
    void candidatesCannotUseRecruiterApplicationRoutes() {
        request(HttpMethod.GET, "/api/applications", "JOB_SEEKER")
                .expectStatus().isForbidden();
        request(HttpMethod.PUT, "/api/applications/42/status?value=HIRED", "CANDIDATE")
                .expectStatus().isForbidden();
        request(HttpMethod.PUT, "/api/applications/42/interview?value=2026-12-01T10:00:00", "JOB_SEEKER")
                .expectStatus().isForbidden();
    }

    @Test
    void recruitersCanManageApplicationsButCannotSubmitThem() {
        request(HttpMethod.GET, "/api/applications", "RECRUITER")
                .expectStatus().isNoContent();
        request(HttpMethod.PUT, "/api/applications/42/status?value=SHORTLISTED", "RECRUITER")
                .expectStatus().isNoContent();
        request(HttpMethod.PUT, "/api/applications/42/interview?value=2026-12-01T10:00:00", "RECRUITER")
                .expectStatus().isNoContent();
        request(HttpMethod.POST, "/api/applications", "RECRUITER")
                .expectStatus().isForbidden();
    }

    @Test
    void jobSeekersCanRequestRecruiterAccessButRecruitersCannot() {
        request(HttpMethod.PUT, "/api/auth/recruiter-request", "JOB_SEEKER")
                .expectStatus().isNoContent();
        request(HttpMethod.PUT, "/api/auth/recruiter-request", "CANDIDATE")
                .expectStatus().isNoContent();
        request(HttpMethod.PUT, "/api/auth/recruiter-request", "RECRUITER")
                .expectStatus().isForbidden();
    }

    @Test
    void onlyAdminsCanAccessAdminRoutesAndAdminCanManageApplications() {
        request(HttpMethod.GET, "/api/admin/users", "ADMIN")
                .expectStatus().isNoContent();
        request(HttpMethod.PUT, "/api/admin/users/member%40example.com/approve?role=RECRUITER", "ADMIN")
                .expectStatus().isNoContent();
        request(HttpMethod.GET, "/api/admin/users", "RECRUITER")
                .expectStatus().isForbidden();
        request(HttpMethod.GET, "/api/admin/users", "JOB_SEEKER")
                .expectStatus().isForbidden();
        request(HttpMethod.PUT, "/api/applications/42/status?value=HIRED", "ADMIN")
                .expectStatus().isNoContent();
    }

    @Test
    void deniesUnknownRoutesAndUnsupportedMethodsByDefault() {
        request(HttpMethod.GET, "/api/auth/unknown", "ADMIN")
                .expectStatus().isForbidden();
        request(HttpMethod.GET, "/api/auth/login", "ADMIN")
                .expectStatus().isForbidden();
        request(HttpMethod.GET, "/api/auth/verify-email", "ADMIN")
                .expectStatus().isForbidden();
        request(HttpMethod.GET, "/api/applications/42/unrecognized", "RECRUITER")
                .expectStatus().isForbidden();
    }

    @Test
    void corsPreflightAllowsConfiguredFrontendOrigin() {
        webClient.options().uri(URI.create("http://gateway.test/api/applications"))
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.OK)
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:5173")
                .expectHeader().value("Access-Control-Allow-Methods", methods ->
                        assertThat(methods).contains("POST"));
    }

    private WebTestClient.ResponseSpec request(HttpMethod method, String path, String role) {
        return webClient.method(method)
                .uri(path)
                .header("Authorization", "Bearer " + token(role))
                .exchange();
    }

    private String token(String role) {
        return Jwts.builder()
                .subject("member@example.com")
                .claim("role", role)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
