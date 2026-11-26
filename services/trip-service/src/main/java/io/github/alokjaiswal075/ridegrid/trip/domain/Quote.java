package io.github.alokjaiswal075.ridegrid.trip.domain;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A price shown to one rider for one route, valid until {@code expiresAt}. Requesting a trip with it locks the fare.
 */
public record Quote(UUID quoteId, UUID riderId, GeoPoint pickup, GeoPoint dropoff, int distanceMeters,
                    int durationSeconds, Money fare, BigDecimal surgeMultiplier, Instant expiresAt) {
}
