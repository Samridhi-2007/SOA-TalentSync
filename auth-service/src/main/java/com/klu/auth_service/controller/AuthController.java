package com.klu.auth_service.controller;

import com.klu.auth_service.dto.*;
import com.klu.auth_service.security.JwtService;
import com.klu.auth_service.service.AuthService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService service;
    private final JwtService jwt;

    public AuthController(AuthService service, JwtService jwt) {
        this.service = service;
        this.jwt = jwt;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(
            @RequestBody RegisterRequest r) {

        try {
            return ResponseEntity.ok(service.register(r));
        } catch (IllegalArgumentException e) {
            return ResponseEntity
                    .badRequest()
                    .body(e.getMessage());
        }
    }

    @PostMapping("/verify-email")
    public ResponseEntity<?> verifyEmail(@RequestBody EmailOtpRequest request) {
        try {
            if (request == null) {
                return ResponseEntity.badRequest().body("Email and verification code are required");
            }
            return ResponseEntity.ok(service.verifyEmail(request.email(), request.otp()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/resend-otp")
    public ResponseEntity<?> resendOtp(@RequestBody EmailOtpResendRequest request) {
        try {
            if (request == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Email is required"));
            }
            return ResponseEntity.ok(Map.of("message", service.resendEmailOtp(request.email())));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(429).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @RequestBody LoginRequest r) {

        try {
            return ResponseEntity.ok(service.login(r));
        } catch (IllegalArgumentException e) {
            return ResponseEntity
                    .status(401)
                    .body(e.getMessage());
        }
    }

    @PutMapping("/recruiter-request")
    public ResponseEntity<?> recruiterRequest(
            @RequestHeader(
                    value = "Authorization",
                    required = false
            ) String header) {

        try {
            if (header == null || !header.startsWith("Bearer ")) {
                return ResponseEntity
                        .status(401)
                        .body("Login required");
            }

            return ResponseEntity.ok(
                    service.requestRecruiter(
                            jwt.getEmail(header.substring(7))
                    )
            );

        } catch (Exception e) {
            return ResponseEntity
                    .badRequest()
                    .body(e.getMessage());
        }
    }

    @GetMapping("/health")
    public String health() {
        return "Auth service is running";
    }
}
