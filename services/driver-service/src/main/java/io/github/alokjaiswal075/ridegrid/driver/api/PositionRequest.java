package io.github.alokjaiswal075.ridegrid.driver.api;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/**
 * A position from a driver's app. Latitude stops at ±85.05112878, the edge of the map projection Redis GEO uses.
 */
public record PositionRequest(
        @NotNull @DecimalMin("-85.05112878") @DecimalMax("85.05112878") Double lat,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {

    public GeoPoint toGeoPoint() {
        return new GeoPoint(lat, lng);
    }
}
