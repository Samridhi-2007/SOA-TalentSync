package com.klu.auth_service.service;

import com.klu.auth_service.dto.*;
import com.klu.auth_service.model.User;
import com.klu.auth_service.repository.UserRepository;
import com.klu.auth_service.security.JwtService;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;

import java.util.List;
import java.util.Map;

@Service
public class AuthService {

    private final UserRepository users;
    private final JwtService jwt;
    private final EmailOtpService emailOtps;

    private final BCryptPasswordEncoder encoder =
            new BCryptPasswordEncoder();

    public AuthService(UserRepository users, JwtService jwt, EmailOtpService emailOtps) {
        this.users = users;
        this.jwt = jwt;
        this.emailOtps = emailOtps;
    }

    @PostConstruct
    public void createDefaultAdmin() {
        if (users.findByEmailIgnoreCase("admin@talentsync.com") == null) {

            users.save(
                    new User(
                            "TalentSync Admin",
                            "admin@talentsync.com",
                            encoder.encode("admin123"),
                            "ADMIN",
                            true
                    )
            );
            User admin = users.findByEmailIgnoreCase("admin@talentsync.com");
            admin.setEmailVerified(true);
            users.save(admin);
        }
    }

    public RegistrationResponse register(RegisterRequest r) {
        if (r == null || r.name() == null || r.name().isBlank()
                || r.email() == null || r.email().isBlank()
                || r.password() == null || r.password().isBlank()) {
            throw new IllegalArgumentException("Name, email, and password are required");
        }

        User existing = users.findByEmailIgnoreCase(r.email().trim());
        if (existing != null && existing.isEmailVerified()) {
            throw new IllegalArgumentException("Email already registered");
        }
        if (existing == null) {
            User user = new User(r.name().trim(), r.email().trim(),
                    encoder.encode(r.password()), "JOB_SEEKER", true);
            user.setEmailVerified(false);
            users.save(user);
        }

        String email = existing == null ? r.email().trim() : existing.getEmail();
        try {
            boolean sent = emailOtps.issue(email);
            return new RegistrationResponse(sent
                    ? "Verification code sent. Check your email to finish registration."
                    : "Account created, but email delivery failed. Use resend after checking mail configuration.", email);
        } catch (IllegalArgumentException cooldown) {
            if (cooldown.getMessage().startsWith("Please wait")) {
                return new RegistrationResponse("An account is awaiting email verification. Enter the code already sent.", email);
            }
            throw cooldown;
        }
    }

    public AuthResponse verifyEmail(String email, String code) {
        User user = users.findByEmailIgnoreCase(email == null ? "" : email.trim());
        if (user == null) {
            throw new IllegalArgumentException("No account is awaiting verification for this email");
        }
        if (user.isEmailVerified()) {
            throw new IllegalArgumentException("Email is already verified. Please sign in.");
        }
        emailOtps.verify(user.getEmail(), code);
        user.setEmailVerified(true);
        users.save(user);
        return new AuthResponse(jwt.createToken(user.getEmail(), user.getRole()),
                user.getName(), user.getEmail(), user.getRole(), user.isApproved());
    }

    public String resendEmailOtp(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        User user = users.findByEmailIgnoreCase(email.trim());
        if (user == null || user.isEmailVerified()) {
            return "If the account is awaiting verification, a new code will be sent when allowed.";
        }
        boolean sent = emailOtps.issue(user.getEmail());
        return sent ? "A new verification code was sent." : "Email delivery failed. Check the Auth Service mail configuration.";
    }

    public AuthResponse login(LoginRequest r) {

        User u = users.findByEmailIgnoreCase(r.email());

        if (u == null ||
                !encoder.matches(r.password(), u.getPassword())) {

            throw new IllegalArgumentException(
                    "Invalid email or password"
            );
        }

        if (!u.isApproved()) {
            throw new IllegalArgumentException(
                    "Account is waiting for admin approval"
            );
        }

        if (!u.isEmailVerified()) {
            throw new IllegalArgumentException("Verify your email before signing in");
        }

        return new AuthResponse(
                jwt.createToken(u.getEmail(), u.getRole()),
                u.getName(),
                u.getEmail(),
                u.getRole(),
                true
        );
    }

    public List<Map<String, Object>> allUsers() {

        return users.findAll()
                .stream()
                .map(u -> Map.<String, Object>of(
                        "name", u.getName(),
                        "email", u.getEmail(),
                        "role", u.getRole(),
                        "approved", u.isApproved(),
                        "emailVerified", u.isEmailVerified(),
                        "recruiterRequested",
                        u.isRecruiterRequested()
                ))
                .toList();
    }

    public Map<String, Object> requestRecruiter(String email) {

        User u = users.findByEmailIgnoreCase(email);

        if (u == null) {
            throw new IllegalArgumentException(
                    "User not found"
            );
        }

        if (!u.getRole().equals("JOB_SEEKER")) {
            throw new IllegalArgumentException(
                    "Only job seekers can request recruiter access"
            );
        }

        u.setRecruiterRequested(true);
        users.save(u);

        return Map.of(
                "message",
                "Recruiter request sent for admin approval",
                "email",
                u.getEmail()
        );
    }

    public Map<String, Object> approve(
            String email,
            String role) {

        User u = users.findByEmailIgnoreCase(email);

        if (u == null) {
            throw new IllegalArgumentException(
                    "User not found"
            );
        }

        String newRole =
                role == null || role.isBlank()
                        ? "JOB_SEEKER"
                        : role.toUpperCase();

        if (newRole.equals("RECRUITER")
                && !u.isRecruiterRequested()) {

            throw new IllegalArgumentException(
                    "User has not requested recruiter access"
            );
        }

        if (!newRole.equals("JOB_SEEKER")
                && !newRole.equals("RECRUITER")) {

            throw new IllegalArgumentException(
                    "Role must be JOB_SEEKER or RECRUITER"
            );
        }

        u.setRole(newRole);
        u.setApproved(true);
        u.setRecruiterRequested(false);

        users.save(u);

        return Map.of(
                "message",
                "Access approved",
                "email",
                u.getEmail(),
                "role",
                u.getRole()
        );
    }
}
