package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.City.Point;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** The cars' geometry: they reach where they're going, never overshoot, and stay in the city. */
class CityTest {

    private static final Point MG_ROAD = new Point(12.9756, 77.6050);
    private static final Point KORAMANGALA = new Point(12.9352, 77.6245);

    @Test
    void distancesAreInMeters() {
        // About 4.9 km apart, as a map measures it
        assertThat(City.distanceMeters(MG_ROAD, KORAMANGALA)).isCloseTo(4_960, within(60.0));
        assertThat(City.distanceMeters(MG_ROAD, MG_ROAD)).isZero();
    }

    @Test
    void aCarMovesTheDistanceAskedTowardsItsTarget() {
        Point next = City.moveTowards(MG_ROAD, KORAMANGALA, 250);

        assertThat(City.distanceMeters(MG_ROAD, next)).isCloseTo(250, within(1.0));
        assertThat(City.distanceMeters(next, KORAMANGALA))
                .isCloseTo(City.distanceMeters(MG_ROAD, KORAMANGALA) - 250, within(1.0));
    }

    @Test
    void aCarStopsExactlyAtItsTargetInsteadOfOvershooting() {
        Point almostThere = City.moveTowards(KORAMANGALA, MG_ROAD, 4_900);

        assertThat(City.moveTowards(almostThere, MG_ROAD, 250)).isEqualTo(MG_ROAD);
    }

    @RepeatedTest(20)
    void randomPointsStayInTheCity() {
        Random random = new Random();
        Point point = City.randomPoint(random);
        Point near = City.randomPointNear(point, 1_000, 5_000, random);

        for (Point p : new Point[] {point, near}) {
            assertThat(p.lat()).isBetween(City.MIN_LAT, City.MAX_LAT);
            assertThat(p.lng()).isBetween(City.MIN_LNG, City.MAX_LNG);
        }
    }

    @Test
    void aPointNearbyIsAboutAsFarAsAsked() {
        Random random = new Random(7);
        for (int i = 0; i < 50; i++) {
            // From the middle of the city, so the edge never cuts the distance short
            assertThat(City.distanceMeters(MG_ROAD, City.randomPointNear(MG_ROAD, 1_000, 3_000, random)))
                    .isBetween(990.0, 3_010.0);
        }
    }
}
