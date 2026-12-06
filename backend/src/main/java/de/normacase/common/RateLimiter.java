package de.normacase.common;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * token bucket per key, for example per technical account
 * no library on purpose so behaviour and limits are exactly testable
 * in a cluster the limit applies per instance, the ingress limits as well
 */
public final class RateLimiter {

    private final long capacity;
    private final double refillPerNano;
    private final Clock clock;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(long requestsPerMinute, Clock clock) {
        this.capacity = Math.max(1, requestsPerMinute);
        this.refillPerNano = capacity / (double) Duration.ofMinutes(1).toNanos();
        this.clock = clock;
    }

    /** {@code Duration.ZERO} when allowed, otherwise the wait until the next free slot */
    public Duration acquire(String key) {
        long now = clock.instant().getEpochSecond() * 1_000_000_000L + clock.instant().getNano();
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(capacity, now));
        synchronized (bucket) {
            bucket.tokens = Math.min(capacity, bucket.tokens + (now - bucket.updated) * refillPerNano);
            bucket.updated = now;
            if (bucket.tokens >= 1) {
                bucket.tokens -= 1;
                return Duration.ZERO;
            }
            return Duration.ofNanos((long) Math.ceil((1 - bucket.tokens) / refillPerNano));
        }
    }

    private static final class Bucket {
        double tokens;
        long updated;

        Bucket(double tokens, long updated) {
            this.tokens = tokens;
            this.updated = updated;
        }
    }
}
