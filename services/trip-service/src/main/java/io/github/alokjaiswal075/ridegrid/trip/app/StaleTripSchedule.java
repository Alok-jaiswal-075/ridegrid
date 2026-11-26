package io.github.alokjaiswal075.ridegrid.trip.app;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the stale-trip sweep every {@code ridegrid.trip.stale.sweep-interval} (60 s). */
@Component
@ConditionalOnBooleanProperty(name = "ridegrid.trip.stale.sweep-enabled", matchIfMissing = true)
public class StaleTripSchedule {

    private final StaleTrips staleTrips;

    public StaleTripSchedule(StaleTrips staleTrips) {
        this.staleTrips = staleTrips;
    }

    @Scheduled(fixedDelayString = "${ridegrid.trip.stale.sweep-interval:60s}")
    public void sweep() {
        staleTrips.cancelStuckTrips();
        staleTrips.reportLongRides();
    }
}
