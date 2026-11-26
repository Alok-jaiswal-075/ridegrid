package io.github.alokjaiswal075.ridegrid.driver.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * A driver's live state as stored in the Redis hash: {@code AVAILABLE}, {@code HELD:<offerId>:<tripId>} or
 * {@code ON_TRIP:<tripId>}, and no entry at all for OFFLINE. The Lua scripts compare these strings exactly, which is
 * how a hold, a confirm or a trip end can only touch the state it expects (compare-and-set).
 */
public record DriverState(DriverStatus status, UUID offerId, UUID tripId) {

    public static final DriverState OFFLINE = new DriverState(DriverStatus.OFFLINE, null, null);
    public static final DriverState AVAILABLE = new DriverState(DriverStatus.AVAILABLE, null, null);

    public DriverState {
        Objects.requireNonNull(status, "status");
        boolean needsTrip = status == DriverStatus.HELD || status == DriverStatus.ON_TRIP;
        if (needsTrip != (tripId != null) || (status == DriverStatus.HELD) != (offerId != null)) {
            throw new IllegalArgumentException("Inconsistent driver state: " + status + " " + offerId + " " + tripId);
        }
    }

    public static DriverState held(UUID offerId, UUID tripId) {
        return new DriverState(DriverStatus.HELD, offerId, tripId);
    }

    public static DriverState onTrip(UUID tripId) {
        return new DriverState(DriverStatus.ON_TRIP, null, tripId);
    }

    /** @param stored the hash value, or null when the driver has no entry */
    public static DriverState parse(String stored) {
        if (stored == null) {
            return OFFLINE;
        }
        String[] parts = stored.split(":");
        return switch (parts[0]) {
            case "AVAILABLE" -> AVAILABLE;
            case "HELD" -> held(UUID.fromString(parts[1]), UUID.fromString(parts[2]));
            case "ON_TRIP" -> onTrip(UUID.fromString(parts[1]));
            default -> throw new IllegalArgumentException("Unknown driver state: " + stored);
        };
    }

    /** The hash value, or null for OFFLINE. */
    public String encode() {
        return switch (status) {
            case OFFLINE -> null;
            case AVAILABLE -> "AVAILABLE";
            case HELD -> "HELD:" + offerId + ":" + tripId;
            case ON_TRIP -> "ON_TRIP:" + tripId;
        };
    }
}
