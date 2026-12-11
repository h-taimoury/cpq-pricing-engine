package com.cpq.ratelimit;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

public class SlidingWindowRateLimiter {

    public record RateLimitDecision(boolean allowed, long retryAfterSeconds) {}

    private static final long WINDOW_MILLIS = 60_000L;

    private final int maxRequestsPerMinute;
    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    public SlidingWindowRateLimiter(int maxRequestsPerMinute, Clock clock) {
        if (maxRequestsPerMinute <= 0) {
            throw new IllegalArgumentException("maxRequestsPerMinute must be positive");
        }
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.clock = clock;
    }

    public RateLimitDecision check(String clientKey) {
        long now = clock.millis();
        long cutoff = now - WINDOW_MILLIS;
        Deque<Long> timestamps = windows.computeIfAbsent(clientKey, ignored -> new ArrayDeque<>());

        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxRequestsPerMinute) {
                long oldest = timestamps.peekFirst();
                long retryMs = Math.max(1_000L, (oldest + WINDOW_MILLIS) - now);
                long retrySec = (retryMs + 999L) / 1_000L;
                return new RateLimitDecision(false, retrySec);
            }
            timestamps.addLast(now);
            return new RateLimitDecision(true, 0L);
        }
    }
}
