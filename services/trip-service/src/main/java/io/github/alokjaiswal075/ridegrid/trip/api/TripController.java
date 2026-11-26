package io.github.alokjaiswal075.ridegrid.trip.api;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.domain.Quote;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/trips")
public class TripController {

    private final Quotes quotes;

    public TripController(Quotes quotes) {
        this.quotes = quotes;
    }

    public record QuoteRequest(@NotNull @Valid LocationRequest pickup, @NotNull @Valid LocationRequest dropoff) {
    }

    public record QuoteResponse(UUID quoteId, Money fare, int distanceMeters, int durationSeconds,
                                BigDecimal surgeMultiplier, GeoPoint pickup, GeoPoint dropoff, Instant expiresAt) {

        static QuoteResponse from(Quote quote) {
            return new QuoteResponse(quote.quoteId(), quote.fare(), quote.distanceMeters(), quote.durationSeconds(),
                    quote.surgeMultiplier(), quote.pickup(), quote.dropoff(), quote.expiresAt());
        }
    }

    /** The price of a route, held for two minutes. */
    @PostMapping("/quotes")
    @PreAuthorize("hasRole('RIDER')")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request, Caller caller) {
        return QuoteResponse.from(quotes.quote(caller.userId(), request.pickup().toGeoPoint(),
                request.dropoff().toGeoPoint()));
    }
}
