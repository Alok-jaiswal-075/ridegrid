package io.github.alokjaiswal075.ridegrid.simulator;

import java.util.random.RandomGenerator;

/**
 * The simulated city: central Bengaluru, inside lat 12.90-13.05 and lng 77.52-77.70 (about 17 by 19 km), and the
 * bit of geometry the cars need. Distances are short, so moving in a straight line on lat and lng is close enough.
 */
public final class City {

    static final double MIN_LAT = 12.90;
    static final double MAX_LAT = 13.05;
    static final double MIN_LNG = 77.52;
    static final double MAX_LNG = 77.70;

    private static final double EARTH_RADIUS_METERS = 6_371_000;

    /**
     * A point, in degrees.
     *
     * @param lat latitude
     * @param lng longitude
     */
    public record Point(double lat, double lng) {
    }

    private City() {
    }

    public static Point randomPoint(RandomGenerator random) {
        return new Point(random.nextDouble(MIN_LAT, MAX_LAT), random.nextDouble(MIN_LNG, MAX_LNG));
    }

    /** A point {@code minMeters} to {@code maxMeters} from {@code from}, in a random direction, inside the city. */
    public static Point randomPointNear(Point from, double minMeters, double maxMeters, RandomGenerator random) {
        double meters = random.nextDouble(minMeters, maxMeters);
        double bearing = random.nextDouble(0, 2 * Math.PI);
        double dLat = Math.toDegrees(meters * Math.cos(bearing) / EARTH_RADIUS_METERS);
        double metersPerRadianOfLng = EARTH_RADIUS_METERS * Math.cos(Math.toRadians(from.lat()));
        double dLng = Math.toDegrees(meters * Math.sin(bearing) / metersPerRadianOfLng);
        return new Point(clamp(from.lat() + dLat, MIN_LAT, MAX_LAT), clamp(from.lng() + dLng, MIN_LNG, MAX_LNG));
    }

    /** Great-circle distance (haversine), in meters. */
    public static double distanceMeters(Point a, Point b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(Math.toRadians(a.lat()))
                * Math.cos(Math.toRadians(b.lat())) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(h));
    }

    /** Moves up to {@code meters} from {@code from} towards {@code to}, and stops exactly at {@code to}. */
    public static Point moveTowards(Point from, Point to, double meters) {
        double distance = distanceMeters(from, to);
        if (distance <= meters) {
            return to;
        }
        double share = meters / distance;
        return new Point(from.lat() + (to.lat() - from.lat()) * share, from.lng() + (to.lng() - from.lng()) * share);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
