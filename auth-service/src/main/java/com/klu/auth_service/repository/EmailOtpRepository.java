package com.klu.auth_service.repository;

import com.klu.auth_service.model.EmailOtp;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmailOtpRepository extends JpaRepository<EmailOtp, Long> {
    Optional<EmailOtp> findByEmailIgnoreCase(String email);
    void deleteByEmailIgnoreCase(String email);
}
