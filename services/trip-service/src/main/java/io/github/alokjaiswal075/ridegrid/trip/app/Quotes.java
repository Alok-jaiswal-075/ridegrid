package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.trip.config.FareProperties;
import io.github.alokjaiswal075.ridegrid.trip.domain.FareCalculator;
import io.github.alokjaiswal075.ridegrid.trip.domain.Quote;
import io.github.alokjaiswal075.ridegrid.trip.infra.QuoteStore;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/** Prices a route for a rider and holds that price for a short while. */
@Service
public class Quotes {

    /** No surge until P11: every quote is at the base tariff. */
    static final BigDecimal NO_SURGE = new BigDecimal("1.00");

    private final FareCalculator fares;
    private final QuoteStore store;
    private final FareProperties properties;
    private final Clock clock;

    public Quotes(FareCalculator fares, QuoteStore store, FareProperties properties, Clock clock) {
        this.fares = fares;
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    public Quote quote(UUID riderId, GeoPoint pickup, GeoPoint dropoff) {
        int distance = fares.distanceMeters(pickup, dropoff);
        int duration = fares.durationSeconds(distance);
        Money fare = fares.fare(distance, duration, NO_SURGE);
        Quote quote = new Quote(UUID.randomUUID(), riderId, pickup, dropoff, distance, duration, fare, NO_SURGE,
                clock.instant().plus(properties.quoteTtl()));
        store.save(quote, properties.quoteTtl());
        return quote;
    }

    public void use(UUID quoteId) {
        store.delete(quoteId);
    }

    /** The rider's own quote while it's still valid; another rider's quote counts as missing. */
    public Optional<Quote> find(UUID riderId, UUID quoteId) {
        return store.find(quoteId).filter(quote -> quote.riderId().equals(riderId));
    }
}
