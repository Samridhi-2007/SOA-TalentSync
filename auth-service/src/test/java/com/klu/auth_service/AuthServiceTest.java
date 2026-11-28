package com.klu.auth_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.klu.auth_service.dto.AuthResponse;
import com.klu.auth_service.dto.RegisterRequest;
import com.klu.auth_service.model.User;
import com.klu.auth_service.repository.UserRepository;
import com.klu.auth_service.security.JwtService;
import com.klu.auth_service.service.AuthService;
import com.klu.auth_service.service.EmailOtpService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AuthServiceTest {
    private UserRepository users;
    private JwtService jwt;
    private EmailOtpService emailOtps;
    private AuthService service;

    @BeforeEach
    void setUp() {
        users = org.mockito.Mockito.mock(UserRepository.class);
        jwt = org.mockito.Mockito.mock(JwtService.class);
        emailOtps = org.mockito.Mockito.mock(EmailOtpService.class);
        service = new AuthService(users, jwt, emailOtps);
    }

    @Test
    void registerCreatesUnverifiedJobSeekerAndRequestsCode() {
        when(users.findByEmailIgnoreCase("new@example.com")).thenReturn(null);
        when(emailOtps.issue("new@example.com")).thenReturn(true);

        var response = service.register(new RegisterRequest("New Candidate", "new@example.com", "Pass123!"));

        assertThat(response.email()).isEqualTo("new@example.com");
        assertThat(response.message()).contains("Verification code sent");
        var saved = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo("JOB_SEEKER");
        assertThat(saved.getValue().isApproved()).isTrue();
        assertThat(saved.getValue().isEmailVerified()).isFalse();
        verify(emailOtps).issue("new@example.com");
        verify(jwt, never()).createToken(any(), any());
    }

    @Test
    void loginRejectsUnverifiedAccountWithoutIssuingToken() {
        String email = "pending@example.com";
        User pending = new User("Pending", email,
                new BCryptPasswordEncoder().encode("Pass123!"), "JOB_SEEKER", true);
        pending.setEmailVerified(false);
        when(users.findByEmailIgnoreCase(email)).thenReturn(pending);

        assertThatThrownBy(() -> service.login(new com.klu.auth_service.dto.LoginRequest(email, "Pass123!")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Verify your email");

        verify(jwt, never()).createToken(any(), any());
    }

    @Test
    void loginIssuesTokenForApprovedVerifiedAccount() {
        String email = "verified@example.com";
        User verified = new User("Verified", email,
                new BCryptPasswordEncoder().encode("Pass123!"), "JOB_SEEKER", true);
        when(users.findByEmailIgnoreCase(email)).thenReturn(verified);
        when(jwt.createToken(email, "JOB_SEEKER")).thenReturn("signed-token");

        AuthResponse response = service.login(new com.klu.auth_service.dto.LoginRequest(email, "Pass123!"));

        assertThat(response.token()).isEqualTo("signed-token");
        assertThat(response.email()).isEqualTo(email);
        assertThat(response.role()).isEqualTo("JOB_SEEKER");
    }
}
