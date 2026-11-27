package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * What dispatch needs from driver-service. Commands that need an answer now go over HTTP; see HttpDriverClient.
 * Any call can throw {@link DriverServiceException} when driver-service is slow or down.
 */
public interface DriverClient {

    /** An available driver near a pickup. */
    record Candidate(UUID driverId, GeoPoint position, int distanceMeters) {
    }

    /** Why a hold did or didn't work; mirrors driver-service's hold script. */
    enum HoldOutcome { HELD, NOT_AVAILABLE, OFFLINE, STALE }

    /** What the rider is told about their driver. */
    record DriverDetails(UUID driverId, String displayName, String vehicleSummary) {
    }

    /** Available, recently pinging drivers, nearest first. */
    List<Candidate> nearby(GeoPoint pickup, double radiusKm, int limit);

    /** Reserves the driver for one offer, for at most {@code ttl}. */
    HoldOutcome hold(UUID driverId, UUID offerId, UUID tripId, Duration ttl);

    /** Gives the driver back. Idempotent: releasing a hold that's already gone is fine. */
    void release(UUID driverId, UUID offerId);

    /** @return true if the hold became the trip, false if the hold for this offer is gone */
    boolean confirm(UUID driverId, UUID offerId, UUID tripId);

    DriverDetails details(UUID driverId);
}
