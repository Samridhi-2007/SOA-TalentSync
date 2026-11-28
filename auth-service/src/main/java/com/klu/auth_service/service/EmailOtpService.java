package com.klu.auth_service.service;

import com.klu.auth_service.model.EmailOtp;
import com.klu.auth_service.repository.EmailOtpRepository;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class EmailOtpService {
    private final EmailOtpRepository otps;
    private final BCryptPasswordEncoder encoder;
    private final EmailSenderService emailSender;
    private final SecureRandom random = new SecureRandom();

    @Value("${otp.expiration-minutes:5}")
    private long expirationMinutes;

    @Value("${otp.resend-cooldown-seconds:60}")
    private long resendCooldownSeconds;

    @Value("${otp.max-attempts:5}")
    private int maxAttempts;

    public EmailOtpService(EmailOtpRepository otps, BCryptPasswordEncoder encoder,
                          EmailSenderService emailSender) {
        this.otps = otps;
        this.encoder = encoder;
        this.emailSender = emailSender;
    }

    public boolean issue(String email) {
        Instant now = Instant.now();
        EmailOtp challenge = otps.findByEmailIgnoreCase(email).orElse(null);
        if (challenge != null && challenge.getCreatedAt().plusSeconds(resendCooldownSeconds).isAfter(now)) {
            throw new IllegalArgumentException("Please wait before requesting another code");
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        Instant expiry = now.plus(Duration.ofMinutes(expirationMinutes));
        if (challenge == null) {
            challenge = new EmailOtp(email, encoder.encode(code), now, expiry);
        } else {
            challenge.replaceCode(encoder.encode(code), now, expiry);
        }
        otps.saveAndFlush(challenge);
        return emailSender.sendVerificationCode(email, code, expirationMinutes);
    }

    public void verify(String email, String code) {
        if (email == null || email.isBlank() || code == null || !code.matches("\\d{6}")) {
            throw new IllegalArgumentException("Enter the email address and six-digit verification code");
        }

        EmailOtp challenge = otps.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new IllegalArgumentException("No active verification code. Request a new one."));
        Instant now = Instant.now();
        if (!challenge.getExpiresAt().isAfter(now)) {
            otps.delete(challenge);
            throw new IllegalArgumentException("Verification code expired. Request a new one.");
        }
        if (challenge.getFailedAttempts() >= maxAttempts) {
            otps.delete(challenge);
            throw new IllegalArgumentException("Too many incorrect attempts. Request a new code.");
        }
        if (!encoder.matches(code, challenge.getCodeHash())) {
            challenge.incrementFailedAttempts();
            otps.saveAndFlush(challenge);
            throw new IllegalArgumentException("Incorrect verification code");
        }

        otps.delete(challenge);
    }
}
