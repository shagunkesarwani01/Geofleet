package com.example.geofleet.service;

import com.example.geofleet.exception.InvalidOtpException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class OtpService {

    private final SlidingWindowRateLimiter rateLimiter;
    private static final String OTP_PREFIX = "otp:";
    private static final String RESET_PREFIX = "pwd_reset:";
    private static final String RESET_TOKEN_PREFIX = "pwd_reset_token:";
    private static final String ATTEMPT_PREFIX = "otp_attempts:";
    private static final int MAX_VERIFY_ATTEMPTS = 5;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final EmailService emailService;

    @Value("${app.otp.ttl-seconds:300}")
    private long otpTtlSeconds;

    @Value("${app.otp.mock-mode:true}")
    private boolean mockMode;

    public String generateAndSendOtp(String email) {
        return createAndDispatch(OTP_PREFIX, email, "OTP");
    }

    public void verifyOtp(String email, String submittedOtp) {
        verifyAndConsume(OTP_PREFIX, email, submittedOtp);
    }

    // ==================== STEP 1: GENERATE PASSWORD RESET OTP ====================
    public String generateAndSendPasswordResetOtp(String email) {
        String normalizedEmail = normalize(email);
        // Invalidate any prior unconsumed reset session token
        redisTemplate.delete(RESET_TOKEN_PREFIX + normalizedEmail);
        return createAndDispatch(RESET_PREFIX, normalizedEmail, "PASSWORD RESET OTP");
    }

    // ==================== STEP 2: VERIFY OTP & ISSUE ONE-TIME RESET TOKEN ========
    public String verifyPasswordResetOtpAndIssueToken(String email, String submittedOtp) {
        verifyAndConsume(RESET_PREFIX, email, submittedOtp);

        String normalizedEmail = normalize(email);
        String resetToken = UUID.randomUUID().toString();
        redisTemplate.opsForValue().set(
                RESET_TOKEN_PREFIX + normalizedEmail,
                resetToken,
                Duration.ofSeconds(otpTtlSeconds)
        );
        return resetToken;
    }

    // ==================== STEP 3: VALIDATE & CONSUME RESET TOKEN =================
    public boolean isResetTokenValid(String email, String token) {
        if (email == null || email.isBlank() || token == null || token.isBlank()) {
            return false;
        }
        String storedToken = redisTemplate.opsForValue().get(RESET_TOKEN_PREFIX + normalize(email));
        return storedToken != null && constantTimeEquals(storedToken, token.trim());
    }

    public void validateAndConsumeResetToken(String email, String token) {
        if (email == null || email.isBlank() || token == null || token.isBlank()) {
            throw new InvalidOtpException("Reset session expired or unauthorized. Please verify OTP again.");
        }
        String normalizedEmail = normalize(email);
        String key = RESET_TOKEN_PREFIX + normalizedEmail;
        String storedToken = redisTemplate.opsForValue().get(key);

        if (storedToken == null || !constantTimeEquals(storedToken, token.trim())) {
            throw new InvalidOtpException("Reset session expired or unauthorized. Please verify OTP again.");
        }
        redisTemplate.delete(key);
    }

    public long getRemainingOtpTtlSeconds(String email) {
        return getRemainingSeconds(OTP_PREFIX, email);
    }

    public long getRemainingResetOtpTtlSeconds(String email) {
        return getRemainingSeconds(RESET_PREFIX, email);
    }

    private String createAndDispatch(String prefix, String email, String logLabel) {
        String normalizedEmail = normalize(email);

        rateLimiter.validateOrThrow("otp:" + normalizedEmail, 3, Duration.ofMinutes(10));
        String otp = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        String redisKey = prefix + normalizedEmail;
        String attemptKey = ATTEMPT_PREFIX + redisKey;

        Duration ttl = Duration.ofSeconds(otpTtlSeconds);
        redisTemplate.opsForValue().set(redisKey, otp, ttl);
        redisTemplate.delete(attemptKey);
        emailService.sendOtpEmail(normalizedEmail, otp, otpTtlSeconds / 60);

        if (mockMode) {
            log.info("[{} MOCK MODE] Email: {} | OTP: {} (valid {}s)", logLabel, normalizedEmail, otp, otpTtlSeconds);
            return otp;
        }
        return null;
    }

    private void verifyAndConsume(String prefix, String email, String submittedOtp) {
        String normalizedEmail = normalize(email);
        String redisKey = prefix + normalizedEmail;
        String attemptKey = ATTEMPT_PREFIX + redisKey;
        String storedOtp = redisTemplate.opsForValue().get(redisKey);

        if (storedOtp == null) {
            redisTemplate.delete(attemptKey);
            throw new InvalidOtpException("OTP has expired. Please request a new OTP.");
        }

        if (submittedOtp == null || !constantTimeEquals(storedOtp, submittedOtp.trim())) {
            Long attempts = redisTemplate.opsForValue().increment(attemptKey);
            if (attempts != null && attempts == 1L) {
                Long remainingTtl = redisTemplate.getExpire(redisKey, TimeUnit.SECONDS);
                if (remainingTtl != null && remainingTtl > 0) {
                    redisTemplate.expire(attemptKey, Duration.ofSeconds(remainingTtl));
                }
            }
            if (attempts != null && attempts >= MAX_VERIFY_ATTEMPTS) {
                redisTemplate.delete(redisKey);
                redisTemplate.delete(attemptKey);
                throw new InvalidOtpException("Too many incorrect OTP attempts. Please request a new OTP.");
            }
            throw new InvalidOtpException("Entered OTP is incorrect.");
        }

        // Atomic one-time consumption
        redisTemplate.delete(redisKey);
        redisTemplate.delete(attemptKey);
    }

    private long getRemainingSeconds(String prefix, String email) {
        if (email == null || email.isBlank()) {
            return otpTtlSeconds;
        }
        Long ttl = redisTemplate.getExpire(prefix + normalize(email), TimeUnit.SECONDS);
        return (ttl != null && ttl > 0) ? ttl : 0L;
    }

    private String normalize(String email) {
        return email.trim().toLowerCase();
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }
}

/*
 * ============================================================================
 * PRODUCTION SECURITY UPGRADES IN OtpService (Interview & Architecture Notes)
 * ============================================================================
 *
 * 1. Brute-Force Attempt Limiting (MAX_VERIFY_ATTEMPTS = 5):
 *    - Kyun: 6-digit OTP ke sirf 10,00,000 (10 lakh) possible combinations hote hain.
 *      Agar koi script chalakar lagatar galat OTP guess kare, toh Redis mein
 *      'otp_attempts:' key par har failed attempt INCR hota hai.
 *    - Behavior: 5 baar galat OTP dalte hi OTP aur attempt counter dono Redis se
 *      delete ho jaate hain aur user ko naya OTP mangwana padta hai.
 *
 * 2. Stale Reset Token Cleanup:
 *    - Kyun: Agar user ne OTP verify karke Step 3 (New Password) ka session token
 *      generate kar liya, par password change kiye bina dobara "Forgot Password"
 *      se naya OTP request kiya, toh purana 'pwd_reset_token:' delete ho jaata hai.
 *    - Behavior: Ek time par sirf latest password-reset session token hi valid rehta hai.
 *
 * 3. Constant-Time OTP Comparison (MessageDigest.isEqual):
 *    - Kyun: Normal String.equals() pehla character mismatch milte hi turant false
 *      return kar deta hai, jisse response-time difference measure karke timing
 *      side-channel attack kiya ja sakta hai.
 *    - Behavior: MessageDigest.isEqual() har byte ko compare karne mein exact same
 *      time leta hai, chahe pehla digit galat ho ya aakhiri.
 * ============================================================================
 */