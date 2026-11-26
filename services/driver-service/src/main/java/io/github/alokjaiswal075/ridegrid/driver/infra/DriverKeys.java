package io.github.alokjaiswal075.ridegrid.driver.infra;

import java.util.List;

/**
 * The Redis keys of live driver state. They share the hash tag {@code {drv}}, so in a Redis Cluster they sit in one
 * slot and a script may touch all of them at once.
 */
public final class DriverKeys {

    /** GEO set of AVAILABLE, fresh drivers: the only index dispatch searches. */
    public static final String AVAILABLE = "rg:{drv}:geo:available";
    /** GEO set of every online driver's last position, whatever their state. */
    public static final String ONLINE = "rg:{drv}:geo:online";
    /** ZSET driverId -> last ping, epoch ms from Redis's clock. */
    public static final String SEEN = "rg:{drv}:seen";
    /** HASH driverId -> {@code AVAILABLE}, {@code HELD:<offerId>:<tripId>} or {@code ON_TRIP:<tripId>}. */
    public static final String STATE = "rg:{drv}:state";
    /** ZSET driverId -> hold deadline, epoch ms: the safety net if dispatch never answers. */
    public static final String HOLDS = "rg:{drv}:holds";

    public static final List<String> ALL = List.of(AVAILABLE, ONLINE, SEEN, STATE, HOLDS);

    private DriverKeys() {
    }
}
