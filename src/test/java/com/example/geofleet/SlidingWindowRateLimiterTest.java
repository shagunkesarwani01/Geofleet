package com.example.geofleet;

import com.example.geofleet.exception.RateLimitExceededException;
import com.example.geofleet.service.SlidingWindowRateLimiter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlidingWindowRateLimiterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @InjectMocks
    private SlidingWindowRateLimiter rateLimiter;

    @Test
    @SuppressWarnings("unchecked")
    void shouldAllowRequestWhenUnderRateLimit() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn(1L);

        assertDoesNotThrow(() ->
                rateLimiter.validateOrThrow("otp:test@geofleet.com", 3, Duration.ofMinutes(10))
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldThrowExceptionWhenRateLimitExceeded() {
        when(redisTemplate.execute(any(DefaultRedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn(0L);

        assertThrows(RateLimitExceededException.class, () ->
                rateLimiter.validateOrThrow("order:customer:1", 5, Duration.ofMinutes(1))
        );
    }
}