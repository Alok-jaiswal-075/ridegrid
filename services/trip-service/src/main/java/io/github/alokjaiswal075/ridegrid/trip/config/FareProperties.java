package io.github.alokjaiswal075.ridegrid.trip.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * {@code ridegrid.trip.fare.*}. Amounts are in paise.
 *
 * @param base       charged on every trip
 * @param perKm      per kilometer of estimated road distance
 * @param perMinute  per minute of estimated driving time
 * @param minimum    the least any trip costs
 * @param roadFactor road distance is the straight line times this (there's no routing engine)
 * @param speedKmh   the average speed used to estimate the duration
 * @param currency   ISO-4217 code of all amounts
 * @param quoteTtl   how long a quoted price is held for the rider
 */
@ConfigurationProperties("ridegrid.trip.fare")
public record FareProperties(
        @DefaultValue("4000") long base,
        @DefaultValue("1200") long perKm,
        @DefaultValue("150") long perMinute,
        @DefaultValue("6000") long minimum,
        @DefaultValue("1.3") BigDecimal roadFactor,
        @DefaultValue("25") int speedKmh,
        @DefaultValue("INR") String currency,
        @DefaultValue("120s") Duration quoteTtl) {
}
