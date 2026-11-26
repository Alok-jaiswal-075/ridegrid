package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.trip.domain.FareCalculator;
import io.github.alokjaiswal075.ridegrid.trip.domain.FareCalculator.Tariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The numbers are worked out by hand in the comments, so a change to the formula shows up as a failure here. */
class FareCalculatorTest {

    private static final BigDecimal NO_SURGE = new BigDecimal("1.00");
    private final FareCalculator standard =
            new FareCalculator(new Tariff(4000, 1200, 150, 6000, new BigDecimal("1.3"), 25, "INR"));

    @Test
    void roadDistanceIsTheStraightLineTimesTheRoadFactor() {
        // 0.01° of latitude is 1,111.95 m on a 6,371,008.8 m sphere; × 1.3 = 1,445.5 m
        int meters = standard.distanceMeters(new GeoPoint(12.97, 77.59), new GeoPoint(12.98, 77.59));

        assertThat(meters).isEqualTo(1446);
    }

    @Test
    void durationAssumesTwentyFiveKilometresAnHour() {
        // 25 km/h is 6.944 m/s
        assertThat(standard.durationSeconds(6_944)).isEqualTo(1000);
    }

    @Test
    void aTypicalTripIsBasePlusDistancePlusTimeRoundedToARupee() {
        // 4,000 + 1,200 × 6.1 km + 150 × 14.667 min = 13,520 paise, rounded to 13,500
        assertThat(standard.fare(6_100, 880, NO_SURGE)).isEqualTo(Money.inr(13_500));
    }

    @Test
    void surgeMultipliesBeforeRounding() {
        // 13,520 × 1.5 = 20,280, rounded to 20,300 (rounding first would give 20,250)
        assertThat(standard.fare(6_100, 880, new BigDecimal("1.50"))).isEqualTo(Money.inr(20_300));
    }

    @Test
    void aShortTripCostsTheMinimum() {
        assertThat(standard.fare(500, 72, NO_SURGE)).isEqualTo(Money.inr(6_000));
    }

    @Test
    void halfARupeeRoundsUp() {
        FareCalculator perKmOnly = new FareCalculator(new Tariff(0, 1000, 0, 0, BigDecimal.ONE, 25, "INR"));

        assertThat(perKmOnly.fare(1_050, 0, NO_SURGE)).isEqualTo(Money.inr(1_100));
        assertThat(perKmOnly.fare(1_049, 0, NO_SURGE)).isEqualTo(Money.inr(1_000));
    }

    @Test
    void theSamePlaceTwiceIsZeroDistance() {
        GeoPoint here = new GeoPoint(12.97, 77.59);

        assertThat(standard.distanceMeters(here, here)).isZero();
    }
}
