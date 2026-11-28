package com.klu.auth_service.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class EmailSenderService {
    private static final Logger log = LoggerFactory.getLogger(EmailSenderService.class);

    private final ObjectProvider<JavaMailSender> mailSender;

    @Value("${otp.delivery-mode:console}")
    private String deliveryMode;

    @Value("${otp.from-address:no-reply@talentsync.local}")
    private String fromAddress;

    @Value("${otp.resend.api-key:}")
    private String resendApiKey;

    public EmailSenderService(ObjectProvider<JavaMailSender> mailSender) {
        this.mailSender = mailSender;
    }

    public boolean sendVerificationCode(String email, String code, long expiryMinutes) {
        if ("resend".equalsIgnoreCase(deliveryMode)) {
            return sendWithResend(email, code, expiryMinutes);
        }

        if ("smtp".equalsIgnoreCase(deliveryMode)) {
            JavaMailSender sender = mailSender.getIfAvailable();
            if (sender == null) {
                log.error("SMTP delivery selected but no JavaMailSender is configured");
                return false;
            }
            try {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(fromAddress);
                message.setTo(email);
                message.setSubject("Verify your TalentSync email");
                message.setText("Your TalentSync verification code is " + code
                        + ". It expires in " + expiryMinutes + " minutes.");
                sender.send(message);
                return true;
            } catch (RuntimeException exception) {
                log.error("Unable to send verification email to {}", email, exception);
                return false;
            }
        }

        // Console delivery is for local development only. Use SMTP for deployed environments.
        log.info("Development email OTP for {}: {} (expires in {} minutes)", email, code, expiryMinutes);
        return true;
    }

    private boolean sendWithResend(String email, String code, long expiryMinutes) {
        if (resendApiKey == null || resendApiKey.isBlank()) {
            log.error("Resend delivery selected but RESEND_API_KEY is not configured");
            return false;
        }
        if (fromAddress == null || fromAddress.isBlank()) {
            log.error("Resend delivery selected but OTP_FROM_ADDRESS is not configured");
            return false;
        }

        try {
            RestClient.create("https://api.resend.com")
                    .post()
                    .uri("/emails")
                    .header("Authorization", "Bearer " + resendApiKey)
                    .body(Map.of(
                            "from", fromAddress,
                            "to", List.of(email),
                            "subject", "Verify your TalentSync email",
                            "text", "Your TalentSync verification code is " + code
                                    + ". It expires in " + expiryMinutes + " minutes."
                    ))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientException exception) {
            log.error("Resend API could not send verification email to {}: {}",
                    email, exception.getMessage());
            return false;
        }
    }
}
