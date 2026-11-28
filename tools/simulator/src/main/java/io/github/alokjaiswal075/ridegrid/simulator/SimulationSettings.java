package io.github.alokjaiswal075.ridegrid.simulator;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;

/**
 * What to simulate, from the command line: {@code --drivers=50 --riders=20 --duration=5m}. application.yaml maps
 * each argument to a {@code sim.*} property and holds the defaults.
 *
 * @param baseUrl              the gateway; the simulator uses nothing else
 * @param drivers              how many drivers go online
 * @param riders               how many riders request trips
 * @param duration             how long riders keep requesting trips. Trips still running then get time to finish
 * @param speed                how much faster than real time the cars drive (1 is 30 km/h)
 * @param acceptRate           the share of offers a driver accepts; the others are declined
 * @param tripsPerRiderPerHour how often a rider asks for a trip, counted from the end of their previous one
 * @param cancelRate           the share of trips a rider cancels while still waiting for a driver
 * @param outDir               where each run writes its CSV of trips
 */
@Validated
@ConfigurationProperties("sim")
public record SimulationSettings(
        @NotNull URI baseUrl,
        @Min(1) @Max(500) int drivers,
        @Min(1) @Max(500) int riders,
        @NotNull Duration duration,
        @DecimalMin("0.1") @DecimalMax("100") double speed,
        @DecimalMin("0") @DecimalMax("1") double acceptRate,
        @DecimalMin("0.1") double tripsPerRiderPerHour,
        @DecimalMin("0") @DecimalMax("1") double cancelRate,
        @NotNull Path outDir) {
}
