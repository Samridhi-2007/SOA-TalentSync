package com.klu.application_service;

import com.klu.application_service.security.JwtService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApplicationControllerTest {

    @Mock
    private ApplicationRepository applications;

    @Mock
    private ApplicationService service;

    @Mock
    private JwtService jwt;

    @InjectMocks
    private ApplicationController controller;

    @Test
    void candidateCanRetrieveTheirOwnApplications() {
        String email = "candidate@example.com";
        List<Application> expected = List.of(new Application());
        when(jwt.read("valid-token")).thenReturn(new JwtService.Claims(email, "JOB_SEEKER"));
        when(service.findByCandidate(email)).thenReturn(expected);

        var response = controller.candidate(email, "Bearer valid-token");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isSameAs(expected);
        verify(service).findByCandidate(email);
    }

    @Test
    void candidateCannotRetrieveAnotherUsersApplications() {
        when(jwt.read("valid-token")).thenReturn(new JwtService.Claims("owner@example.com", "JOB_SEEKER"));

        var response = controller.candidate("other@example.com", "Bearer valid-token");

        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void pipelineIncludesRejectedApplications() {
        when(applications.countByStatus("APPLIED")).thenReturn(11L);
        when(applications.countByStatus("SHORTLISTED")).thenReturn(7L);
        when(applications.countByStatus("INTERVIEW")).thenReturn(4L);
        when(applications.countByStatus("HIRED")).thenReturn(2L);
        when(applications.countByStatus("REJECTED")).thenReturn(3L);

        Map<String, Long> pipeline = controller.pipeline();

        assertThat(pipeline).containsExactlyInAnyOrderEntriesOf(Map.of(
                "applied", 11L,
                "shortlisted", 7L,
                "interview", 4L,
                "hired", 2L,
                "rejected", 3L
        ));
    }
}
