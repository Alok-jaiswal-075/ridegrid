package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.trip.domain.Quote;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.infra.IdempotencyStore;
import io.github.alokjaiswal075.ridegrid.trip.infra.IdempotencyStore.Begin;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A rider requesting a trip with a quote. Three guarantees meet here:
 *
 * <ul>
 *   <li>The same {@code Idempotency-Key} twice gives one trip (Redis {@code SET NX}).</li>
 *   <li>A rider never has two active trips (the partial unique index, which also settles two different keys
 *   racing each other).</li>
 *   <li>The rider pays the quoted price, and only while the quote is valid.</li>
 * </ul>
 */
@Service
public class TripRequests {

    public static final String IDEMPOTENCY_KEY_REQUIRED = "IDEMPOTENCY_KEY_REQUIRED";
    public static final String REQUEST_IN_PROGRESS = "REQUEST_IN_PROGRESS";
    public static final String QUOTE_EXPIRED = "QUOTE_EXPIRED";
    public static final String ACTIVE_TRIP_EXISTS = "ACTIVE_TRIP_EXISTS";

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{1,64}");
    private static final String ONE_ACTIVE_TRIP_INDEX = "trips_one_active_per_rider";

    /** The trip, and whether this request created it (201) or repeated an earlier one (200). */
    public record Outcome(Trip trip, boolean created) {
    }

    private final Quotes quotes;
    private final IdempotencyStore idempotency;
    private final TripRepository trips;
    private final TripEvents events;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public TripRequests(Quotes quotes, IdempotencyStore idempotency, TripRepository trips, TripEvents events,
                        PlatformTransactionManager transactionManager, Clock clock) {
        this.quotes = quotes;
        this.idempotency = idempotency;
        this.trips = trips;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public Outcome request(UUID riderId, String idempotencyKey, UUID quoteId) {
        if (idempotencyKey == null || !KEY.matcher(idempotencyKey).matches()) {
            throw ApiException.badRequest(IDEMPOTENCY_KEY_REQUIRED,
                    "Send an Idempotency-Key header of 1-64 letters, digits, '.', '_', ':' or '-'");
        }
        Begin begin = idempotency.begin(riderId, idempotencyKey);
        if (begin instanceof Begin.InProgress) {
            throw ApiException.conflict(REQUEST_IN_PROGRESS, "A request with this Idempotency-Key is still running");
        }
        if (begin instanceof Begin.Done(UUID tripId)) {
            return new Outcome(trips.findById(tripId).orElseThrow(), false);
        }
        try {
            Trip trip = transactions.execute(status -> create(riderId, quoteId));
            idempotency.complete(riderId, idempotencyKey, trip.id());
            quotes.use(quoteId);
            return new Outcome(trip, true);
        } catch (RuntimeException e) {
            // Nothing was created, so the key must not remember this attempt
            idempotency.abandon(riderId, idempotencyKey);
            throw e;
        }
    }

    private Trip create(UUID riderId, UUID quoteId) {
        Quote quote = quotes.find(riderId, quoteId).orElseThrow(() -> ApiException.unprocessable(QUOTE_EXPIRED,
                "This quote has expired or isn't yours; ask for a new one"));
        Trip trip = Trip.request(riderId, quote.pickup(), quote.dropoff(), quote.distanceMeters(),
                quote.durationSeconds(), quote.fare(), quote.surgeMultiplier(), clock.instant());
        try {
            trips.saveAndFlush(trip);
        } catch (DataIntegrityViolationException e) {
            if (violates(e, ONE_ACTIVE_TRIP_INDEX)) {
                throw ApiException.conflict(ACTIVE_TRIP_EXISTS, "You already have a trip in progress");
            }
            throw e;
        }
        // Same transaction as the insert: the trip and its announcement commit together or not at all
        events.record(trip, EventTypes.TRIP_REQUESTED);
        return trip;
    }

    private static boolean violates(DataIntegrityViolationException e, String constraint) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return constraint.equals(violation.getConstraintName());
            }
        }
        return false;
    }
}
