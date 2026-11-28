package com.klu.recruitement_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RecruitmentControllerTest {
    private ApplicationClient applications;
    private RecruitmentController controller;

    @BeforeEach
    void setUp() {
        applications = mock(ApplicationClient.class);
        controller = new RecruitmentController(applications);
    }

    @Test
    void healthReportsRunningService() {
        assertThat(controller.health()).containsEntry("service", "Recruitment Service")
                .containsEntry("status", "running");
    }

    @Test
    void pipelineReturnsCountsFromApplicationService() {
        Map<String, Long> counts = Map.of("applied", 4L, "shortlisted", 2L, "interview", 1L, "hired", 0L);
        when(applications.pipeline()).thenReturn(counts);

        assertThat(controller.pipeline()).isEqualTo(counts);
        verify(applications).pipeline();
    }
}
