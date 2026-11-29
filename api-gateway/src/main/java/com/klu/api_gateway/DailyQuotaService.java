package com.klu.api_gateway;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Mono;

@Service
class DailyQuotaService {
    private final QuotaCounter counter;
    private final Clock clock;
    private final long defaultLimit;
    private final long candidateLimit;
    private final long recruiterLimit;
    private final long adminLimit;

    DailyQuotaService(
            QuotaCounter counter,
            Clock clock,
            @Value("${talentsync.gateway.quota.daily.default:100}") long defaultLimit,
            @Value("${talentsync.gateway.quota.daily.candidate:200}") long candidateLimit,
            @Value("${talentsync.gateway.quota.daily.recruiter:1000}") long recruiterLimit,
            @Value("${talentsync.gateway.quota.daily.admin:5000}") long adminLimit) {
        this.counter = counter;
        this.clock = clock;
        if (defaultLimit < 1 || candidateLimit < 1 || recruiterLimit < 1 || adminLimit < 1) {
            throw new IllegalArgumentException("Daily quota limits must be positive");
        }
        this.defaultLimit = defaultLimit;
        this.candidateLimit = candidateLimit;
        this.recruiterLimit = recruiterLimit;
        this.adminLimit = adminLimit;
    }

    Mono<QuotaDecision> consume(String identity, String role) {
        Instant now = clock.instant();
        LocalDate utcDate = now.atZone(ZoneOffset.UTC).toLocalDate();
        Instant resetAt = utcDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        String normalizedRole = role == null ? "ANONYMOUS" : role.trim().toUpperCase(Locale.ROOT);
        long limit = limitFor(normalizedRole);
        String key = "talentsync:api-quota:" + normalizedRole + ":"
                + IdentityDigest.sha256(identity) + ":" + utcDate;

        return counter.consume(key, limit, resetAt)
                .map(remaining -> new QuotaDecision(
                        remaining >= 0,
                        limit,
                        Math.max(remaining, 0),
                        resetAt));
    }

    private long limitFor(String role) {
        return switch (role) {
            case "JOB_SEEKER", "CANDIDATE" -> candidateLimit;
            case "RECRUITER" -> recruiterLimit;
            case "ADMIN" -> adminLimit;
            default -> defaultLimit;
        };
    }
}

record QuotaDecision(boolean allowed, long limit, long remaining, Instant resetAt) {
}
