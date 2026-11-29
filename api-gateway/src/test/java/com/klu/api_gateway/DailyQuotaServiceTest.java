package com.klu.api_gateway;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentCaptor.forClass;

class DailyQuotaServiceTest {
    private static final Instant FIXED_TIME = Instant.parse("2026-07-12T23:59:59Z");

    @Test
    void assignsIndependentRoleAwareQuotasAndExpiresAtNextUtcMidnight() {
        QuotaCounter counter = mock(QuotaCounter.class);
        when(counter.consume(anyString(), anyLong(), any())).thenReturn(Mono.just(9L));
        DailyQuotaService service = service(counter, Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        service.consume("alice@example.com", "CANDIDATE").block();
        service.consume("bob@example.com", "CANDIDATE").block();
        service.consume("alice@example.com", "RECRUITER").block();
        service.consume("admin@example.com", "ADMIN").block();

        var keys = forClass(String.class);
        var limits = forClass(Long.class);
        var expirations = forClass(Instant.class);
        verify(counter, times(4)).consume(keys.capture(), limits.capture(), expirations.capture());

        assertThat(keys.getAllValues()).doesNotHaveDuplicates();
        assertThat(keys.getAllValues()).allSatisfy(key -> assertThat(key).doesNotContain("alice@example.com"));
        assertThat(limits.getAllValues()).containsExactly(10L, 10L, 50L, 100L);
        assertThat(expirations.getAllValues()).containsOnly(Instant.parse("2026-07-13T00:00:00Z"));
    }

    @Test
    void reportsExhaustionWithoutNegativeRemainingAndUsesANewDateKeyAfterReset() {
        QuotaCounter exhaustedCounter = mock(QuotaCounter.class);
        when(exhaustedCounter.consume(anyString(), anyLong(), any())).thenReturn(Mono.just(-1L));
        DailyQuotaService exhaustedService = service(
                exhaustedCounter,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        QuotaDecision exhausted = exhaustedService.consume("member@example.com", "JOB_SEEKER").block();

        assertThat(exhausted).isNotNull();
        assertThat(exhausted.allowed()).isFalse();
        assertThat(exhausted.remaining()).isZero();
        assertThat(exhausted.limit()).isEqualTo(10L);

        QuotaCounter resetCounter = mock(QuotaCounter.class);
        when(resetCounter.consume(anyString(), anyLong(), any())).thenReturn(Mono.just(9L));
        DailyQuotaService beforeReset = service(resetCounter, Clock.fixed(FIXED_TIME, ZoneOffset.UTC));
        DailyQuotaService afterReset = service(
                resetCounter,
                Clock.fixed(Instant.parse("2026-07-13T00:00:00Z"), ZoneOffset.UTC));
        beforeReset.consume("member@example.com", "CANDIDATE").block();
        afterReset.consume("member@example.com", "CANDIDATE").block();

        var keys = forClass(String.class);
        var expirations = forClass(Instant.class);
        verify(resetCounter, times(2)).consume(keys.capture(), anyLong(), expirations.capture());
        List<String> capturedKeys = new ArrayList<>(keys.getAllValues());
        assertThat(capturedKeys.get(0)).isNotEqualTo(capturedKeys.get(1));
        assertThat(capturedKeys.get(0)).endsWith("2026-07-12");
        assertThat(capturedKeys.get(1)).endsWith("2026-07-13");
        assertThat(expirations.getAllValues()).containsExactly(
                Instant.parse("2026-07-13T00:00:00Z"),
                Instant.parse("2026-07-14T00:00:00Z"));
    }

    private DailyQuotaService service(QuotaCounter counter, Clock clock) {
        return new DailyQuotaService(counter, clock, 5, 10, 50, 100);
    }
}
