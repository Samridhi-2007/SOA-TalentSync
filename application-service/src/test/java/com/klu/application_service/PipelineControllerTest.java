package com.klu.application_service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PipelineControllerTest {

    @Mock
    private ApplicationRepository applications;

    @InjectMocks
    private PipelineController controller;

    @Test
    void recruitmentPipelineIncludesRejectedApplications() {
        when(applications.countByStatus("APPLIED")).thenReturn(10L);
        when(applications.countByStatus("SHORTLISTED")).thenReturn(6L);
        when(applications.countByStatus("INTERVIEW")).thenReturn(4L);
        when(applications.countByStatus("HIRED")).thenReturn(2L);
        when(applications.countByStatus("REJECTED")).thenReturn(3L);

        Map<String, Long> pipeline = controller.pipeline();

        assertThat(pipeline).containsExactlyInAnyOrderEntriesOf(Map.of(
                "applied", 10L,
                "shortlisted", 6L,
                "interview", 4L,
                "hired", 2L,
                "rejected", 3L
        ));
    }
}
