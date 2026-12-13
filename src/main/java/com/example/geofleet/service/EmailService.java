package com.example.geofleet.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:no-reply@geofleet.local}")
    private String fromAddress;

    @Async
    public void sendOtpEmail(String toEmail, String otp, long ttlMinutes) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(toEmail);
            message.setSubject("GeoFleet Account Verification OTP");
            message.setText("""
                    Welcome to GeoFleet!

                    Your 6-digit verification code is: %s

                    This code will expire in %d minutes. If you did not request this, please ignore this email.
                    """.formatted(otp, ttlMinutes));

            mailSender.send(message);
            log.info("Verification OTP email dispatched to {}", toEmail);
        } catch (Exception ex) {
            log.warn("SMTP email delivery failed for {} (check mail credentials or use mock-mode): {}",
                    toEmail, ex.getMessage());
        }
    }
}