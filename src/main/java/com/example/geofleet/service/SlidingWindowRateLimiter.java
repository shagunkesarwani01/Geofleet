package com.example.geofleet.service;

import com.example.geofleet.exception.RateLimitExceededException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SlidingWindowRateLimiter {

    private static final String SLIDING_WINDOW_LUA = """
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]

            redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
            local currentCount = redis.call('ZCARD', key)

            if currentCount >= limit then
                return 0
            end

            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, window)
            return 1
            """;

    private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>(SLIDING_WINDOW_LUA, Long.class);

    private final StringRedisTemplate redisTemplate;

    public void validateOrThrow(String bucketKey, int maxRequests, Duration window) {
        String redisKey = "rate_limit:swl:" + bucketKey;
        long nowMs = System.currentTimeMillis();
        long windowMs = window.toMillis();
        String uniqueMember = nowMs + ":" + UUID.randomUUID();

        Long allowed = redisTemplate.execute(
                SCRIPT,
                List.of(redisKey),
                String.valueOf(nowMs),
                String.valueOf(windowMs),
                String.valueOf(maxRequests),
                uniqueMember
        );

        if (allowed == null || allowed == 0L) {
            throw new RateLimitExceededException(
                    "429 Too Many Requests: Rate limit exceeded. Please try again after a few minutes."
            );
        }
    }
}