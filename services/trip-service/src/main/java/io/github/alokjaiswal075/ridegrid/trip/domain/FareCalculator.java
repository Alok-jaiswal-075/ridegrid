package io.github.alokjaiswal075.ridegrid.trip.domain;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Estimates a trip's distance, duration and fare. Pure arithmetic, in {@link BigDecimal} on paise, so a fare never
 * picks up floating-point error.
 *
 * <p>{@code fare = max(minimum, round100((base + perKm × km + perMinute × minutes) × surge))}, where round100 rounds
 * to the nearest whole rupee (100 paise).
 */
public final class FareCalculator {

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** The tariff, in paise. */
    public record Tariff(long base, long perKm, long perMinute, long minimum, BigDecimal roadFactor, int speedKmh,
                         String currency) {

        public Tariff {
            Objects.requireNonNull(roadFactor, "roadFactor");
            Objects.requireNonNull(currency, "currency");
            if (speedKmh <= 0) {
                throw new IllegalArgumentException("speedKmh must be positive");
            }
        }
    }

    private final Tariff tariff;

    public FareCalculator(Tariff tariff) {
        this.tariff = tariff;
    }

    /** Straight-line (haversine) distance times the road factor, in whole meters. */
    public int distanceMeters(GeoPoint from, GeoPoint to) {
        double lat1 = Math.toRadians(from.lat());
        double lat2 = Math.toRadians(to.lat());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(to.lng() - from.lng());
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double straight = 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(a));
        return BigDecimal.valueOf(straight).multiply(tariff.roadFactor()).setScale(0, RoundingMode.HALF_UP).intValue();
    }

    /** At the tariff's average speed, in whole seconds. */
    public int durationSeconds(int distanceMeters) {
        double metersPerSecond = tariff.speedKmh() * 1000.0 / 3600.0;
        return (int) Math.round(distanceMeters / metersPerSecond);
    }

    public Money fare(int distanceMeters, int durationSeconds, BigDecimal surgeMultiplier) {
        BigDecimal km = BigDecimal.valueOf(distanceMeters).divide(THOUSAND);
        BigDecimal minutes = BigDecimal.valueOf(durationSeconds).divide(SIXTY, 4, RoundingMode.HALF_UP);
        BigDecimal raw = BigDecimal.valueOf(tariff.base())
                .add(BigDecimal.valueOf(tariff.perKm()).multiply(km))
                .add(BigDecimal.valueOf(tariff.perMinute()).multiply(minutes))
                .multiply(surgeMultiplier);
        long rounded = raw.divide(HUNDRED, 0, RoundingMode.HALF_UP).multiply(HUNDRED).longValueExact();
        return new Money(Math.max(tariff.minimum(), rounded), tariff.currency());
    }
}
