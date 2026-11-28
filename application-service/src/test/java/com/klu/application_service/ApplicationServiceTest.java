package com.klu.application_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ApplicationServiceTest {
    private ApplicationRepository applications;
    private JobClient jobs;
    private ApplicationService service;

    @BeforeEach
    void setUp() {
        applications = mock(ApplicationRepository.class);
        jobs = mock(JobClient.class);
        service = new ApplicationService(applications, jobs);
    }

    @Test
    void createUsesCanonicalJobTitleAndAppliedStatus() {
        Application application = new Application();
        application.setJobId(10L);
        application.setJobTitle("Client supplied title");
        application.setCandidate("candidate@example.com");
        when(applications.existsByCandidateIgnoreCaseAndJobId("candidate@example.com", 10L)).thenReturn(false);
        when(jobs.getJob(10L)).thenReturn(
                new JobSummary(10L, "Backend Engineer", "Engineering", "Build APIs", "OPEN"));
        when(applications.save(any(Application.class))).thenAnswer(call -> call.getArgument(0));

        Application result = service.create(application);

        assertThat(result.getJobTitle()).isEqualTo("Backend Engineer");
        assertThat(result.getStatus()).isEqualTo("APPLIED");
        verify(applications).save(application);
    }

    @Test
    void createRejectsDuplicateAndDoesNotCallJobService() {
        Application application = new Application();
        application.setJobId(10L);
        application.setJobTitle("Backend Engineer");
        application.setCandidate("candidate@example.com");
        when(applications.existsByCandidateIgnoreCaseAndJobId("candidate@example.com", 10L)).thenReturn(true);

        assertThatThrownBy(() -> service.create(application))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already applied");

        verify(jobs, never()).getJob(any());
    }

    @Test
    void updateStatusChangesExistingApplication() {
        Application application = new Application();
        application.setStatus("APPLIED");
        when(applications.findById(3L)).thenReturn(Optional.of(application));
        when(applications.save(application)).thenReturn(application);

        Application result = service.updateStatus(3L, " shortlisted ");

        assertThat(result.getStatus()).isEqualTo("SHORTLISTED");
        verify(applications).save(application);
    }

    @Test
    void updateStatusRejectsUnknownValue() {
        assertThatThrownBy(() -> service.updateStatus(3L, "WAITING"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid application status");
        verify(applications, never()).findById(3L);
    }
}
