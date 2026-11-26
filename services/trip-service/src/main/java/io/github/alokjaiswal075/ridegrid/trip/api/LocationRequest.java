package io.github.alokjaiswal075.ridegrid.trip.api;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** A pickup or dropoff. The latitude limit matches the driver search index (Redis GEO). */
public record LocationRequest(
        @NotNull @DecimalMin("-85.05112878") @DecimalMax("85.05112878") Double lat,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {

    public GeoPoint toGeoPoint() {
        return new GeoPoint(lat, lng);
    }
}
