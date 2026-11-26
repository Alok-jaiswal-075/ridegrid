package io.github.alokjaiswal075.ridegrid.trip.config;

import io.github.alokjaiswal075.ridegrid.trip.domain.FareCalculator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class FareConfig {

    @Bean
    public FareCalculator fareCalculator(FareProperties fare) {
        return new FareCalculator(new FareCalculator.Tariff(fare.base(), fare.perKm(), fare.perMinute(),
                fare.minimum(), fare.roadFactor(), fare.speedKmh(), fare.currency()));
    }
}
