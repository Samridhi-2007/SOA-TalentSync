package com.klu.application_service;

import feign.FeignException;
import feign.Request;
import feign.RetryableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApplicationServiceApplicationTests {

    @Mock
    private ApplicationRepository applications;

    @Mock
    private JobClient jobs;

    @InjectMocks
    private ApplicationService service;

    @Test
    void createsApplicationUsingTitleReturnedByJobService() {
        Application application = application(1L, "candidate@example.com", null);
        when(jobs.getJob(1L)).thenReturn(new JobSummary(1L, "Backend Engineer", "Engineering", "", "OPEN"));
        when(applications.save(application)).thenReturn(application);

        Application result = service.create(application);

        assertThat(result.getJobTitle()).isEqualTo("Backend Engineer");
        assertThat(result.getStatus()).isEqualTo("APPLIED");
        verify(jobs).getJob(1L);
        verify(applications).save(application);
    }

    @Test
    void rejectsSubmissionWithoutJobId() {
        Application application = application(null, "candidate@example.com", null);

        assertThatIllegalArgumentException().isThrownBy(() -> service.create(application))
                .withMessage("jobId and candidate are required");
        verify(jobs, never()).getJob(any());
    }

    @Test
    void rejectsSubmissionWithoutCandidate() {
        Application application = application(1L, " ", null);

        assertThatIllegalArgumentException().isThrownBy(() -> service.create(application))
                .withMessage("jobId and candidate are required");
        verify(jobs, never()).getJob(any());
    }

    @Test
    void returnsJobNotFoundForFeign404() {
        Application application = application(1L, "candidate@example.com", null);
        FeignException notFound = org.mockito.Mockito.mock(FeignException.class);
        when(notFound.status()).thenReturn(404);
        when(jobs.getJob(1L)).thenThrow(notFound);

        assertThatIllegalArgumentException().isThrownBy(() -> service.create(application))
                .withMessage("Job not found");
        verify(applications, never()).save(any());
    }

    @Test
    void reportsFeign500AsJobServiceUnavailable() {
        assertJobServiceUnavailableForFeignStatus(500);
    }

    @Test
    void reportsTimeoutAsJobServiceUnavailable() {
        Application application = application(1L, "candidate@example.com", null);
        RetryableException timeout = retryableException(new SocketTimeoutException("timed out"));
        when(jobs.getJob(1L)).thenThrow(timeout);

        assertThatThrownBy(() -> service.create(application))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(exception -> ((ResponseStatusException) exception).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void reportsConnectionFailureAsJobServiceUnavailable() {
        Application application = application(1L, "candidate@example.com", null);
        RetryableException connectionFailure = retryableException(new ConnectException("connection refused"));
        when(jobs.getJob(1L)).thenThrow(connectionFailure);

        assertThatThrownBy(() -> service.create(application))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(exception -> ((ResponseStatusException) exception).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void rejectsDuplicateApplicationsBeforeCallingJobService() {
        Application application = application(1L, "candidate@example.com", null);
        when(applications.existsByCandidateIgnoreCaseAndJobId("candidate@example.com", 1L)).thenReturn(true);

        assertThatIllegalArgumentException().isThrownBy(() -> service.create(application))
                .withMessage("You have already applied for this job.");
        verify(jobs, never()).getJob(any());
        verify(applications, never()).save(any());
    }

    @Test
    void findsApplicationsForTheRequestedCandidate() {
        List<Application> expected = List.of(application(1L, "candidate@example.com", "Engineer"));
        when(applications.findByCandidateIgnoreCaseOrderBySubmittedAtDesc("candidate@example.com"))
                .thenReturn(expected);

        assertThat(service.findByCandidate("candidate@example.com")).isSameAs(expected);
    }

    @Test
    void rejectsInvalidApplicationStatus() {
        assertThatIllegalArgumentException().isThrownBy(() -> service.updateStatus(7L, "UNKNOWN"))
                .withMessageContaining("Invalid application status");
        verify(applications, never()).findById(7L);
    }

    @Test
    void allowsForwardApplicationStatusTransition() {
        Application application = application(1L, "candidate@example.com", "Engineer");
        when(applications.findById(7L)).thenReturn(Optional.of(application));
        when(applications.save(application)).thenReturn(application);

        Application result = service.updateStatus(7L, "SHORTLISTED");

        assertThat(result.getStatus()).isEqualTo("SHORTLISTED");
        verify(applications).save(application);
    }

    @Test
    void rejectsSkippingApplicationStages() {
        Application application = application(1L, "candidate@example.com", "Engineer");
        when(applications.findById(7L)).thenReturn(Optional.of(application));

        assertThatIllegalArgumentException().isThrownBy(() -> service.updateStatus(7L, "HIRED"))
                .withMessageContaining("Invalid application status transition");
        verify(applications, never()).save(any());
    }

    @Test
    void schedulesFutureInterview() {
        Application application = application(1L, "candidate@example.com", "Engineer");
        LocalDateTime interviewAt = LocalDateTime.now().plusDays(1);
        when(applications.findById(7L)).thenReturn(Optional.of(application));
        when(applications.save(application)).thenReturn(application);

        Application result = service.updateInterviewTime(7L, interviewAt);

        assertThat(result.getInterviewAt()).isEqualTo(interviewAt);
        verify(applications).save(application);
    }

    @Test
    void rejectsPastInterviewTime() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> service.updateInterviewTime(7L, LocalDateTime.now().minusMinutes(1))
        ).withMessage("Interview time must be in the future");
        verify(applications, never()).findById(7L);
    }

    @Test
    void rejectsMissingInterviewTime() {
        assertThatIllegalArgumentException().isThrownBy(() -> service.updateInterviewTime(7L, null))
                .withMessage("Interview time must be in the future");
    }

    @Test
    void reportsMissingApplicationWhenUpdatingStatus() {
        when(applications.findById(7L)).thenReturn(Optional.empty());

        assertThatIllegalArgumentException().isThrownBy(() -> service.updateStatus(7L, "SHORTLISTED"))
                .withMessage("Application not found");
    }

    @Test
    void reportsMissingApplicationWhenSchedulingInterview() {
        when(applications.findById(7L)).thenReturn(Optional.empty());

        assertThatIllegalArgumentException().isThrownBy(
                () -> service.updateInterviewTime(7L, LocalDateTime.now().plusDays(1))
        ).withMessage("Application not found");
    }

    private void assertJobServiceUnavailableForFeignStatus(int status) {
        Application application = application(1L, "candidate@example.com", null);
        FeignException serviceError = org.mockito.Mockito.mock(FeignException.class);
        when(serviceError.status()).thenReturn(status);
        when(jobs.getJob(1L)).thenThrow(serviceError);

        assertThatThrownBy(() -> service.create(application))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(exception -> ((ResponseStatusException) exception).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verify(applications, never()).save(any());
    }

    private Application application(Long jobId, String candidate, String jobTitle) {
        Application application = new Application();
        application.setJobId(jobId);
        application.setCandidate(candidate);
        application.setJobTitle(jobTitle);
        return application;
    }

    private RetryableException retryableException(Exception cause) {
        Request request = Request.create(
                Request.HttpMethod.GET,
                "/api/jobs/1",
                Map.of(),
                new byte[0],
                StandardCharsets.UTF_8
        );
        return new RetryableException(
                -1,
                cause.getMessage(),
                Request.HttpMethod.GET,
                cause,
                (Long) null,
                request
        );
    }
}
