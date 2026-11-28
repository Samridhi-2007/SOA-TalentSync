package com.klu.application_service;

import org.springframework.stereotype.Service;
import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.time.LocalDateTime;

@Service
public class ApplicationService {
    private static final List<String> ALLOWED_STATUSES = List.of(
            "APPLIED", "SHORTLISTED", "INTERVIEW", "HIRED", "REJECTED"
    );

    private final ApplicationRepository applications;
    private final JobClient jobs;

    public ApplicationService(ApplicationRepository applications, JobClient jobs) {
        this.applications = applications;
        this.jobs = jobs;
    }

    public synchronized Application create(Application application) {
        validateApplication(application);
        if (applications.existsByCandidateIgnoreCaseAndJobId(application.getCandidate(), application.getJobId())) {
            throw new IllegalArgumentException("You have already applied for this job.");
        }
        try {
            JobSummary job = jobs.getJob(application.getJobId());
            application.setJobTitle(job.title());
        } catch (FeignException exception) {
            if (exception.status() == HttpStatus.NOT_FOUND.value()) {
                throw new IllegalArgumentException("Job not found", exception);
            }
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Job service is unavailable",
                    exception
            );
        }
        application.setStatus("APPLIED");
        return applications.save(application);
    }

    public List<Application> findByCandidate(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            throw new IllegalArgumentException("Candidate email is required");
        }
        return applications.findByCandidateIgnoreCaseOrderBySubmittedAtDesc(candidate);
    }

    public Application updateStatus(Long id, String value) {
        String status = value == null ? "" : value.trim().toUpperCase();
        if (!ALLOWED_STATUSES.contains(status)) {
            throw new IllegalArgumentException("Invalid application status. Allowed values: " + ALLOWED_STATUSES);
        }

        Application application = applications.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Application not found"));
        if (!isAllowedTransition(application.getStatus(), status)) {
            throw new IllegalArgumentException(
                    "Invalid application status transition from " + application.getStatus() + " to " + status
            );
        }
        if (status.equalsIgnoreCase(application.getStatus())) {
            return application;
        }
        application.setStatus(status);
        return applications.save(application);
    }

    public Application updateInterviewTime(Long id, LocalDateTime interviewAt) {
        if (interviewAt == null || !interviewAt.isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("Interview time must be in the future");
        }
        Application application = applications.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Application not found"));
        application.setInterviewAt(interviewAt);
        return applications.save(application);
    }

    private void validateApplication(Application application) {
        if (application == null || application.getJobId() == null || application.getCandidate() == null
                || application.getCandidate().isBlank()) {
            throw new IllegalArgumentException("jobId and candidate are required");
        }
    }

    private boolean isAllowedTransition(String currentStatus, String nextStatus) {
        if (currentStatus == null) {
            return false;
        }
        if (currentStatus.equalsIgnoreCase(nextStatus)) {
            return true;
        }
        return switch (currentStatus.toUpperCase()) {
            case "APPLIED" -> "SHORTLISTED".equals(nextStatus) || "REJECTED".equals(nextStatus);
            case "SHORTLISTED" -> "INTERVIEW".equals(nextStatus) || "REJECTED".equals(nextStatus);
            case "INTERVIEW" -> "HIRED".equals(nextStatus) || "REJECTED".equals(nextStatus);
            default -> false;
        };
    }
}
