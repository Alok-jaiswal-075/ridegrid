package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverKeys;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.UUID;

/** Direct reads and writes of the live-state keys, to set up and check what the scripts do. */
final class RedisDriverTestSupport {

    private final StringRedisTemplate redis;

    RedisDriverTestSupport(StringRedisTemplate redis) {
        this.redis = redis;
    }

    void clear() {
        redis.delete(DriverKeys.ALL);
    }

    void setState(UUID driverId, DriverState state) {
        redis.opsForHash().put(DriverKeys.STATE, driverId.toString(), state.encode());
    }

    String rawState(UUID driverId) {
        return (String) redis.opsForHash().get(DriverKeys.STATE, driverId.toString());
    }

    /** Pretends the driver's last ping was this long ago, in Redis's own clock. */
    void lastSeenAgo(UUID driverId, long millis) {
        redis.opsForZSet().add(DriverKeys.SEEN, driverId.toString(), redisNowMillis() - millis);
    }

    Double seen(UUID driverId) {
        return redis.opsForZSet().score(DriverKeys.SEEN, driverId.toString());
    }

    Double holdDeadline(UUID driverId) {
        return redis.opsForZSet().score(DriverKeys.HOLDS, driverId.toString());
    }

    void setHoldDeadlineAgo(UUID driverId, long millis) {
        redis.opsForZSet().add(DriverKeys.HOLDS, driverId.toString(), redisNowMillis() - millis);
    }

    Point position(String geoKey, UUID driverId) {
        List<Point> points = redis.opsForGeo().position(geoKey, driverId.toString());
        return points == null || points.isEmpty() ? null : points.getFirst();
    }

    long redisNowMillis() {
        Long now = redis.execute(connection -> connection.serverCommands().time(), true);
        return now == null ? System.currentTimeMillis() : now;
    }
}
