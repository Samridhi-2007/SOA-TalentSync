package com.klu.recruitement_service;

import feign.FeignException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecruitementServiceApplicationTests {

    @Mock
    private ApplicationClient applications;

    @InjectMocks
    private RecruitmentController controller;

    @Test
    void healthReturnsRunningStatus() {
        assertThat(controller.health()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "service", "Recruitment Service",
                "status", "running"
        ));
    }

    @Test
    void pipelineForwardsAllFiveCountsFromApplicationService() {
        Map<String, Long> expected = pipelineCounts(3L, 2L, 1L, 4L, 5L);
        when(applications.pipeline()).thenReturn(expected);

        assertThat(controller.pipeline()).isEqualTo(expected);
        verify(applications).pipeline();
    }

    @Test
    void pipelineForwardsZeroCountsForAllFiveStatuses() {
        Map<String, Long> expected = pipelineCounts(0L, 0L, 0L, 0L, 0L);
        when(applications.pipeline()).thenReturn(expected);

        assertThat(controller.pipeline()).containsExactlyInAnyOrderEntriesOf(expected);
        verify(applications).pipeline();
    }

    @Test
    void mapsFeignFailureToServiceUnavailable() {
        FeignException failure = org.mockito.Mockito.mock(FeignException.class);
        when(applications.pipeline()).thenThrow(failure);

        assertThatThrownBy(() -> controller.pipeline())
                .isInstanceOf(ResponseStatusException.class)
                .extracting(exception -> ((ResponseStatusException) exception).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private Map<String, Long> pipelineCounts(
            long applied,
            long shortlisted,
            long interview,
            long hired,
            long rejected
    ) {
        return Map.of(
                "applied", applied,
                "shortlisted", shortlisted,
                "interview", interview,
                "hired", hired,
                "rejected", rejected
        );
    }
}
