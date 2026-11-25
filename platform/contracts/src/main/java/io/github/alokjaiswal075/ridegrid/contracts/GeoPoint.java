package io.github.alokjaiswal075.ridegrid.contracts;

/**
 * A WGS-84 coordinate. The order is always latitude first in RideGrid code and JSON.
 * Redis GEO commands take longitude first, so convert carefully at that boundary.
 */
public record GeoPoint(double lat, double lng) {

    public GeoPoint {
        if (!(lat >= -90 && lat <= 90)) {
            throw new IllegalArgumentException("lat must be within [-90, 90], was " + lat);
        }
        if (!(lng >= -180 && lng <= 180)) {
            throw new IllegalArgumentException("lng must be within [-180, 180], was " + lng);
        }
    }
}
