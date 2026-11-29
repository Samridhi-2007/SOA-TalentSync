package com.klu.job_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class JobControllerTest {
    private JobRepository jobs;
    private JobController controller;

    @BeforeEach
    void setUp() {
        jobs = mock(JobRepository.class);
        controller = new JobController(jobs, "job-service:8082");
    }

    @Test
    void createValidJobReturnsCreatedAndDefaultsStatusToOpen() {
        Job job = new Job("Backend Engineer", "Engineering", "Build APIs");
        when(jobs.save(any(Job.class))).thenAnswer(call -> call.getArgument(0));

        ResponseEntity<?> response = controller.create(job);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(((Job) response.getBody()).getStatus()).isEqualTo("OPEN");
        verify(jobs).save(job);
    }

    @Test
    void createJobWithMissingTitleReturnsBadRequest() {
        ResponseEntity<?> response = controller.create(new Job(" ", "Engineering", "Build APIs"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isEqualTo("Title, department, and description are required");
    }

    @Test
    void deleteExistingJobReturnsNoContent() {
        Job job = new Job("Backend Engineer", "Engineering", "Build APIs");
        when(jobs.findById(7L)).thenReturn(Optional.of(job));

        ResponseEntity<Void> response = controller.delete(7L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(jobs).delete(job);
    }
}
