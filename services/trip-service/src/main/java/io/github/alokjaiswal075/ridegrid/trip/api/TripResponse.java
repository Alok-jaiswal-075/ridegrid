package io.github.alokjaiswal075.ridegrid.trip.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.trip.domain.CancelledBy;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A trip as riders, drivers and admins see it. Steps that haven't happened yet are left out. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TripResponse(
        UUID id,
        TripStatus status,
        UUID riderId,
        UUID driverId,
        DriverInfo driver,
        GeoPoint pickup,
        GeoPoint dropoff,
        Money fare,
        BigDecimal surgeMultiplier,
        int distanceMeters,
        int durationSeconds,
        Instant requestedAt,
        Instant assignedAt,
        Instant arrivedAt,
        Instant startedAt,
        Instant completedAt,
        CancelledBy cancelledBy,
        String cancelReason) {

    public static TripResponse from(Trip trip) {
        DriverInfo driver = trip.driverName() == null ? null
                : new DriverInfo(trip.driverName(), trip.vehicleSummary() == null ? "" : trip.vehicleSummary());
        return new TripResponse(trip.id(), trip.status(), trip.riderId(), trip.driverId(), driver, trip.pickup(),
                trip.dropoff(), trip.fare(), trip.surgeMultiplier(), trip.distanceMeters(), trip.durationSeconds(),
                trip.requestedAt(), trip.assignedAt(), trip.arrivedAt(), trip.startedAt(), trip.completedAt(),
                trip.cancelledBy(), trip.cancelReason());
    }
}
