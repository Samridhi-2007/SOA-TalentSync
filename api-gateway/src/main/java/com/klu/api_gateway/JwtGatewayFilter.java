package com.klu.api_gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

@Component
public class JwtGatewayFilter implements GlobalFilter, Ordered {
    static final String USER_ID_ATTRIBUTE = JwtGatewayFilter.class.getName() + ".userId";
    static final String USER_ROLE_ATTRIBUTE = JwtGatewayFilter.class.getName() + ".userRole";

    private final SecretKey key;
    public JwtGatewayFilter(@Value("${jwt.secret}") String secret) { key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)); }

    @Override public int getOrder() { return -1; }

    @Override public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        HttpMethod method = exchange.getRequest().getMethod();
        if (method == HttpMethod.OPTIONS) return chain.filter(exchange);
        String header = exchange.getRequest().getHeaders().getFirst("Authorization");
        if (isPublic(path, method)) {
            authenticateIdentity(exchange, header);
            return chain.filter(exchange);
        }

        if (!authenticateIdentity(exchange, header)) return unauthorized(exchange);
        String role = exchange.getAttribute(USER_ROLE_ATTRIBUTE);
        if (!allowed(path, method, role)) return forbidden(exchange);

        return chain.filter(exchange);
    }

    private boolean authenticateIdentity(ServerWebExchange exchange, String header) {
        if (header == null || !header.startsWith("Bearer ")) return false;
        try {
            String token = header.substring(7);
            var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            String subject = claims.getSubject();
            String role = claims.get("role", String.class);
            if (subject == null || subject.isBlank() || role == null || role.isBlank()) return false;
            exchange.getAttributes().put(USER_ID_ATTRIBUTE, subject);
            exchange.getAttributes().put(USER_ROLE_ATTRIBUTE, role);
            return true;
        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isPublic(String path, HttpMethod method) {
        if (method == HttpMethod.POST
                && (path.equals("/api/auth/register")
                || path.equals("/api/auth/login")
                || path.equals("/api/auth/verify-email")
                || path.equals("/api/auth/resend-otp"))) {
            return true;
        }
        if (method != HttpMethod.GET) return false;
        return path.equals("/api/auth/health")
                || path.equals("/api/jobs")
                || isSingleSegmentChild(path, "/api/jobs")
                || path.equals("/api/recruitment/pipeline");
    }

    private boolean allowed(String path, HttpMethod method, String role) {
        if (path.equals("/api/auth/recruiter-request") && method == HttpMethod.PUT) {
            return isCandidateRole(role);
        }
        if (method == HttpMethod.GET
                && (path.equals("/api/recruitment/health") || path.equals("/api/applications/pipeline"))) {
            return isAuthenticatedRole(role);
        }
        if (isAdminRoute(path, method)) return isRole(role, "ADMIN");
        if (isJobMutation(path, method)) return isRecruiterRole(role);
        if (path.equals("/api/applications") && method == HttpMethod.GET) return isRecruiterRole(role);
        if (path.equals("/api/applications") && method == HttpMethod.POST) return isCandidateRole(role);
        if (isCandidateApplicationRoute(path, method)) return isCandidateRole(role);
        if (isRecruiterApplicationRoute(path, method)) return isRecruiterRole(role);
        if (isCandidateProfileRoute(path, method)) return isCandidateRole(role);
        if (isResumeRoute(path, method)) {
            return isCandidateRole(role) || isRecruiterRole(role);
        }
        return false;
    }

    private boolean isAdminRoute(String path, HttpMethod method) {
        return (path.equals("/api/admin/users") && method == HttpMethod.GET)
                || (isTwoSegmentChild(path, "/api/admin/users")
                && path.endsWith("/approve")
                && method == HttpMethod.PUT);
    }

    private boolean isJobMutation(String path, HttpMethod method) {
        if (path.equals("/api/jobs")) return method == HttpMethod.POST;
        return isSingleSegmentChild(path, "/api/jobs")
                && (method == HttpMethod.PUT || method == HttpMethod.DELETE);
    }

    private boolean isCandidateApplicationRoute(String path, HttpMethod method) {
        return method == HttpMethod.GET && isSingleSegmentChild(path, "/api/applications/candidate");
    }

    private boolean isRecruiterApplicationRoute(String path, HttpMethod method) {
        if (method != HttpMethod.PUT) return false;
        return isTwoSegmentChild(path, "/api/applications")
                && (path.endsWith("/status") || path.endsWith("/interview"));
    }

    private boolean isCandidateProfileRoute(String path, HttpMethod method) {
        return (isSingleSegmentChild(path, "/api/candidates")
                && (method == HttpMethod.GET || method == HttpMethod.PUT))
                || (isTwoSegmentChild(path, "/api/candidates")
                && path.endsWith("/resume")
                && method == HttpMethod.POST);
    }

    private boolean isResumeRoute(String path, HttpMethod method) {
        return isTwoSegmentChild(path, "/api/candidates")
                && path.endsWith("/resume")
                && method == HttpMethod.GET;
    }

    private boolean isSingleSegmentChild(String path, String parent) {
        String prefix = parent + "/";
        return path.startsWith(prefix)
                && path.length() > prefix.length()
                && path.indexOf('/', prefix.length()) < 0;
    }

    private boolean isTwoSegmentChild(String path, String parent) {
        String prefix = parent + "/";
        if (!path.startsWith(prefix)) return false;
        int separator = path.indexOf('/', prefix.length());
        return separator > prefix.length()
                && separator < path.length() - 1
                && path.indexOf('/', separator + 1) < 0;
    }

    private boolean isCandidateRole(String role) {
        return isRole(role, "JOB_SEEKER") || isRole(role, "CANDIDATE");
    }

    private boolean isAuthenticatedRole(String role) {
        return isCandidateRole(role) || isRecruiterRole(role);
    }

    private boolean isRecruiterRole(String role) {
        return isRole(role, "RECRUITER") || isRole(role, "ADMIN");
    }

    private boolean isRole(String role, String expected) {
        return expected.equalsIgnoreCase(role);
    }

    private Mono<Void> unauthorized(ServerWebExchange e) { e.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED); return e.getResponse().setComplete(); }
    private Mono<Void> forbidden(ServerWebExchange e) { e.getResponse().setStatusCode(HttpStatus.FORBIDDEN); return e.getResponse().setComplete(); }
}
