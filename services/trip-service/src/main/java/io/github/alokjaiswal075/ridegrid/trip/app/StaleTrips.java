package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.trip.config.StaleTripProperties;
import io.github.alokjaiswal075.ridegrid.trip.domain.CancelledBy;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Makes sure every trip ends. A trip still waiting for a driver after 10 minutes, or assigned but not started after
 * 30, is cancelled by the system with a trip.cancelled event, so dispatch stops and the driver is freed.
 *
 * <p>Each trip is cancelled in its own transaction, after checking again that it's still stuck. If anything moved it
 * meanwhile (the driver, or the same sweep on another instance), the version check makes this attempt fail, and it
 * is skipped: no lock is held across the batch, and running on every instance is safe.
 */
@Service
public class StaleTrips {

    static final String NO_DRIVER_IN_TIME = "No driver was found in time";
    static final String NO_PROGRESS = "The trip made no progress for too long";

    private static final Logger log = LoggerFactory.getLogger(StaleTrips.class);
    private static final Set<TripStatus> WAITING_FOR_DRIVER = Set.of(TripStatus.REQUESTED);
    private static final Set<TripStatus> NOT_STARTED = Set.of(TripStatus.DRIVER_ASSIGNED, TripStatus.DRIVER_ARRIVED);

    private final TripRepository trips;
    private final TripEvents events;
    private final TransactionTemplate transactions;
    private final StaleTripProperties properties;
    private final Clock clock;

    public StaleTrips(TripRepository trips, TripEvents events, PlatformTransactionManager transactionManager,
                      StaleTripProperties properties, Clock clock) {
        this.trips = trips;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.clock = clock;
    }

    /** @return the trips this run cancelled */
    public List<UUID> cancelStuckTrips() {
        List<UUID> cancelled = new ArrayList<>();
        cancelled.addAll(cancelStuck(WAITING_FOR_DRIVER, properties.requestedTimeout(), NO_DRIVER_IN_TIME));
        cancelled.addAll(cancelStuck(NOT_STARTED, properties.assignedTimeout(), NO_PROGRESS));
        if (!cancelled.isEmpty()) {
            log.warn("Cancelled {} trips that stopped moving: {}", cancelled.size(), cancelled);
        }
        return cancelled;
    }

    /** Long rides are only reported: a real ride may be long, and only a person can tell. */
    public List<UUID> reportLongRides() {
        List<UUID> longRides = trips.findIdsStuckSince(Set.of(TripStatus.IN_PROGRESS),
                clock.instant().minus(properties.inProgressAlert()), PageRequest.of(0, properties.batch()));
        if (!longRides.isEmpty()) {
            log.warn("{} rides in progress for more than {}, please check: {}", longRides.size(),
                    properties.inProgressAlert(), longRides);
        }
        return longRides;
    }

    private List<UUID> cancelStuck(Set<TripStatus> statuses, Duration timeout, String reason) {
        Instant cutoff = clock.instant().minus(timeout);
        List<UUID> candidates = trips.findIdsStuckSince(statuses, cutoff, PageRequest.of(0, properties.batch()));
        return candidates.stream().filter(id -> cancelIfStillStuck(id, statuses, cutoff, reason)).toList();
    }

    private boolean cancelIfStillStuck(UUID tripId, Set<TripStatus> statuses, Instant cutoff, String reason) {
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> {
                Trip trip = trips.findById(tripId).orElse(null);
                if (trip == null || !statuses.contains(trip.status()) || !trip.updatedAt().isBefore(cutoff)) {
                    return false;
                }
                trip.cancel(CancelledBy.SYSTEM, reason, clock.instant());
                events.record(trip, EventTypes.TRIP_CANCELLED);
                return true;
            }));
        } catch (ObjectOptimisticLockingFailureException e) {
            log.debug("Trip {} moved while being swept; leaving it", tripId);
            return false;
        }
    }
}
