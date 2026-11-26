package io.github.alokjaiswal075.ridegrid.trip.api;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.TripProgress;
import io.github.alokjaiswal075.ridegrid.trip.app.TripQueries;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.trip.domain.Quote;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/trips")
public class TripController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final Quotes quotes;
    private final TripRequests requests;
    private final TripQueries queries;
    private final TripProgress progress;

    public TripController(Quotes quotes, TripRequests requests, TripQueries queries, TripProgress progress) {
        this.quotes = quotes;
        this.requests = requests;
        this.queries = queries;
        this.progress = progress;
    }

    public record CancelRequest(@Size(max = 200) String reason) {
    }

    public record TripRequest(@NotNull UUID quoteId) {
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

    /** 201 with the new trip; 200 with the same trip when the Idempotency-Key was already used. */
    @PostMapping
    @PreAuthorize("hasRole('RIDER')")
    public ResponseEntity<TripResponse> request(@Valid @RequestBody TripRequest request,
                                                @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String key,
                                                Caller caller) {
        TripRequests.Outcome outcome = requests.request(caller.userId(), key, request.quoteId());
        return ResponseEntity.status(outcome.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(TripResponse.from(outcome.trip()));
    }

    /** The caller's trips, newest first. */
    @GetMapping
    @PreAuthorize("hasAnyRole('RIDER', 'DRIVER')")
    public PageResponse<TripResponse> history(@RequestParam(defaultValue = "0") @Min(0) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                              Caller caller) {
        return PageResponse.of(queries.history(caller, page, size), TripResponse::from);
    }

    /** The trip's rider or driver, or an admin. */
    @GetMapping("/{tripId}")
    public TripResponse get(@PathVariable UUID tripId, Caller caller) {
        return TripResponse.from(queries.visibleTo(caller, tripId));
    }

    /** The rider, or the assigned driver, before the ride starts. The body is optional. */
    @PostMapping("/{tripId}/cancel")
    public TripResponse cancel(@PathVariable UUID tripId, @Valid @RequestBody(required = false) CancelRequest request,
                               Caller caller) {
        String reason = request == null ? null : request.reason();
        return TripResponse.from(progress.cancel(caller, tripId, reason));
    }

    @PostMapping("/{tripId}/arrived")
    @PreAuthorize("hasRole('DRIVER')")
    public TripResponse arrived(@PathVariable UUID tripId, Caller caller) {
        return TripResponse.from(progress.arrived(caller, tripId));
    }

    @PostMapping("/{tripId}/start")
    @PreAuthorize("hasRole('DRIVER')")
    public TripResponse start(@PathVariable UUID tripId, Caller caller) {
        return TripResponse.from(progress.start(caller, tripId));
    }

    @PostMapping("/{tripId}/complete")
    @PreAuthorize("hasRole('DRIVER')")
    public TripResponse complete(@PathVariable UUID tripId, Caller caller) {
        return TripResponse.from(progress.complete(caller, tripId));
    }
}
