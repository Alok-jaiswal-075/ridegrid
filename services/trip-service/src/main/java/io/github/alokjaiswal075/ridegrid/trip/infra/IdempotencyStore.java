package io.github.alokjaiswal075.ridegrid.trip.infra;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/**
 * Remembers each rider's {@code Idempotency-Key} for a day, under {@code rg:idem:<riderId>:<key>}: first
 * {@code PENDING} while the request is being worked on, then the id of the trip it created.
 *
 * <p>{@code PENDING} is a short lease, not a day: if the service dies between committing the trip and recording its
 * id, the key frees itself after the lease. A retry then reaches the database, where the one-active-trip index
 * stops a second trip, so the lease only bounds how long a crashed request blocks its key.
 */
@Component
public class IdempotencyStore {

    static final String PENDING = "PENDING";
    static final Duration PENDING_LEASE = Duration.ofSeconds(30);
    static final Duration REMEMBER_FOR = Duration.ofDays(1);

    /** What {@link #begin} found. */
    public sealed interface Begin {
        /** The key is new and now reserved for this request. */
        record Started() implements Begin {
        }

        /** Another request with this key is still being worked on. */
        record InProgress() implements Begin {
        }

        /** This key already created a trip. */
        record Done(UUID tripId) implements Begin {
        }
    }

    private final StringRedisTemplate redis;

    public IdempotencyStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Reserves the key with {@code SET NX}, so of two identical requests only one goes ahead. */
    public Begin begin(UUID riderId, String key) {
        String redisKey = redisKey(riderId, key);
        if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(redisKey, PENDING, PENDING_LEASE))) {
            return new Begin.Started();
        }
        String value = redis.opsForValue().get(redisKey);
        if (value == null) {
            // The lease ran out between our two commands; try once more
            return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(redisKey, PENDING, PENDING_LEASE))
                    ? new Begin.Started()
                    : new Begin.InProgress();
        }
        return PENDING.equals(value) ? new Begin.InProgress() : new Begin.Done(UUID.fromString(value));
    }

    /** Called after the trip committed. */
    public void complete(UUID riderId, String key, UUID tripId) {
        redis.opsForValue().set(redisKey(riderId, key), tripId.toString(), REMEMBER_FOR);
    }

    /** Frees the key after a request that created nothing, so the client can retry with it. */
    public void abandon(UUID riderId, String key) {
        redis.delete(redisKey(riderId, key));
    }

    static String redisKey(UUID riderId, String key) {
        return "rg:idem:" + riderId + ":" + key;
    }
}
