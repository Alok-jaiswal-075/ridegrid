package io.github.alokjaiswal075.ridegrid.driver.infra;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Live driver state in Redis. Every change runs one Lua script from {@code src/main/resources/redis}, so the check
 * and the change happen as one step that nothing can interleave with.
 */
@Component
public class LiveDriverStore {

    /** Outcome of {@code online.lua}. */
    public enum OnlineResult { CAME_ONLINE, ALREADY_ONLINE }

    /** Outcome of {@code ping.lua}. */
    public enum PingResult { RECORDED, OFFLINE }

    /** Outcome of {@code hold.lua}. */
    public enum HoldResult { HELD, NOT_AVAILABLE, OFFLINE, STALE }

    /** One online driver as the admin map shows them. */
    public record OnlineDriver(UUID driverId, GeoPoint position, DriverState state, Instant lastSeenAt) {
    }

    /** One search hit. */
    public record NearbyDriver(UUID driverId, GeoPoint position, int distanceMeters) {
    }

    private static final RedisScript<Long> ONLINE = script("online");
    private static final RedisScript<Long> PING = script("ping");
    private static final RedisScript<Long> OFFLINE = script("offline");
    private static final RedisScript<Long> HOLD = script("hold");
    private static final RedisScript<Long> RELEASE = script("release");
    private static final RedisScript<Long> CONFIRM = script("confirm");
    private static final RedisScript<Long> END_TRIP = script("end-trip");
    private static final RedisScript<List<String>> SWEEP_SILENT = listScript("sweep-silent");
    private static final RedisScript<List<String>> SWEEP_HOLDS = listScript("sweep-holds");
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final RedisScript<List<List<String>>> NEARBY = (RedisScript) listScript("nearby");

    private static final List<String> POSITION_KEYS =
            List.of(DriverKeys.AVAILABLE, DriverKeys.ONLINE, DriverKeys.SEEN, DriverKeys.STATE);

    private final StringRedisTemplate redis;

    public LiveDriverStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public OnlineResult online(UUID driverId, GeoPoint position) {
        long result = run(ONLINE, POSITION_KEYS, driverId.toString(), lng(position), lat(position));
        return result == 1 ? OnlineResult.CAME_ONLINE : OnlineResult.ALREADY_ONLINE;
    }

    public PingResult ping(UUID driverId, GeoPoint position) {
        long result = run(PING, POSITION_KEYS, driverId.toString(), lng(position), lat(position));
        return result == 1 ? PingResult.RECORDED : PingResult.OFFLINE;
    }

    public void offline(UUID driverId) {
        run(OFFLINE, DriverKeys.ALL, driverId.toString());
    }

    /** Available drivers who pinged within {@code staleAfter}, nearest first. */
    public List<NearbyDriver> nearby(GeoPoint from, int radiusMeters, int limit, Duration staleAfter) {
        List<List<String>> rows = redis.execute(NEARBY, List.of(DriverKeys.AVAILABLE, DriverKeys.SEEN),
                lng(from), lat(from), Integer.toString(radiusMeters), Integer.toString(limit),
                Long.toString(staleAfter.toMillis()));
        if (rows == null) {
            return List.of();
        }
        return rows.stream()
                .map(row -> new NearbyDriver(
                        UUID.fromString(row.get(0)),
                        new GeoPoint(Double.parseDouble(row.get(3)), Double.parseDouble(row.get(2))),
                        (int) Math.round(Double.parseDouble(row.get(1)))))
                .toList();
    }

    public HoldResult hold(UUID driverId, UUID offerId, UUID tripId, Duration ttl, Duration staleAfter) {
        long result = run(HOLD, List.of(DriverKeys.AVAILABLE, DriverKeys.SEEN, DriverKeys.STATE, DriverKeys.HOLDS),
                driverId.toString(), offerId.toString(), tripId.toString(),
                Long.toString(ttl.toMillis()), Long.toString(staleAfter.toMillis()));
        return switch ((int) result) {
            case 1 -> HoldResult.HELD;
            case 0 -> HoldResult.NOT_AVAILABLE;
            case -1 -> HoldResult.OFFLINE;
            case -2 -> HoldResult.STALE;
            default -> throw new IllegalStateException("hold.lua returned " + result);
        };
    }

    /** @return false if the driver wasn't held for this offer, which is fine: releasing is idempotent */
    public boolean release(UUID driverId, UUID offerId) {
        return run(RELEASE, List.of(DriverKeys.AVAILABLE, DriverKeys.ONLINE, DriverKeys.STATE, DriverKeys.HOLDS),
                driverId.toString(), offerId.toString()) == 1;
    }

    /** @return false if the hold for exactly this offer and trip is gone */
    public boolean confirm(UUID driverId, UUID offerId, UUID tripId) {
        return run(CONFIRM, List.of(DriverKeys.STATE, DriverKeys.HOLDS),
                driverId.toString(), offerId.toString(), tripId.toString()) == 1;
    }

    /** @return false if the driver isn't held for or driving this trip, so a repeated event changes nothing */
    public boolean endTrip(UUID driverId, UUID tripId, Duration staleAfter) {
        return run(END_TRIP, DriverKeys.ALL, driverId.toString(), tripId.toString(),
                Long.toString(staleAfter.toMillis())) == 1;
    }

    /** Takes drivers silent for longer than {@code staleAfter} off the map. @return the drivers swept */
    public List<UUID> sweepSilent(Duration staleAfter, int batch) {
        return ids(redis.execute(SWEEP_SILENT, DriverKeys.ALL,
                Long.toString(staleAfter.toMillis()), Integer.toString(batch)));
    }

    /** Releases holds past their deadline. @return the drivers whose hold expired */
    public List<UUID> sweepExpiredHolds(int batch) {
        return ids(redis.execute(SWEEP_HOLDS,
                List.of(DriverKeys.AVAILABLE, DriverKeys.ONLINE, DriverKeys.STATE, DriverKeys.HOLDS),
                Integer.toString(batch)));
    }

    /**
     * Every driver on the map with position, state and last ping. Read with a few plain commands rather than one
     * script, so it's a near-instant snapshot, not an atomic one: good enough for a display.
     */
    public List<OnlineDriver> onlineDrivers() {
        Set<String> ids = redis.opsForZSet().range(DriverKeys.ONLINE, 0, -1);
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<String> members = new ArrayList<>(ids);
        List<Point> positions = redis.opsForGeo().position(DriverKeys.ONLINE, members.toArray(String[]::new));
        List<Object> states = redis.opsForHash().multiGet(DriverKeys.STATE, new ArrayList<>(members));
        List<Double> seen = redis.opsForZSet().score(DriverKeys.SEEN, members.toArray());
        List<OnlineDriver> drivers = new ArrayList<>(members.size());
        for (int i = 0; i < members.size(); i++) {
            Point position = positions == null ? null : positions.get(i);
            if (position == null) {
                continue;
            }
            Double lastSeen = seen == null ? null : seen.get(i);
            drivers.add(new OnlineDriver(
                    UUID.fromString(members.get(i)),
                    new GeoPoint(position.getY(), position.getX()),
                    DriverState.parse((String) states.get(i)),
                    lastSeen == null ? null : Instant.ofEpochMilli(lastSeen.longValue())));
        }
        return drivers;
    }

    /** How many drivers are in each live state right now (OFFLINE drivers have no entry and aren't counted). */
    public Map<DriverStatus, Long> countByState() {
        Map<DriverStatus, Long> counts = new EnumMap<>(DriverStatus.class);
        for (DriverStatus status : DriverStatus.values()) {
            if (status != DriverStatus.OFFLINE) {
                counts.put(status, 0L);
            }
        }
        for (Object stored : redis.opsForHash().values(DriverKeys.STATE)) {
            counts.merge(DriverState.parse((String) stored).status(), 1L, Long::sum);
        }
        return counts;
    }

    public DriverState state(UUID driverId) {
        Object stored = redis.opsForHash().get(DriverKeys.STATE, driverId.toString());
        return DriverState.parse((String) stored);
    }

    public Optional<Instant> lastSeen(UUID driverId) {
        Double millis = redis.opsForZSet().score(DriverKeys.SEEN, driverId.toString());
        return Optional.ofNullable(millis).map(ms -> Instant.ofEpochMilli(ms.longValue()));
    }

    private long run(RedisScript<Long> script, List<String> keys, String... args) {
        Long result = redis.execute(script, keys, (Object[]) args);
        if (result == null) {
            throw new IllegalStateException("Redis script returned nothing");
        }
        return result;
    }

    /** Redis GEO takes longitude first. */
    private static String lng(GeoPoint position) {
        return Double.toString(position.lng());
    }

    private static String lat(GeoPoint position) {
        return Double.toString(position.lat());
    }

    private static List<UUID> ids(List<String> raw) {
        return raw == null ? List.of() : raw.stream().map(UUID::fromString).toList();
    }

    private static RedisScript<Long> script(String name) {
        return RedisScript.of(new ClassPathResource("redis/" + name + ".lua"), Long.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RedisScript<List<String>> listScript(String name) {
        return (RedisScript) RedisScript.of(new ClassPathResource("redis/" + name + ".lua"), List.class);
    }
}
