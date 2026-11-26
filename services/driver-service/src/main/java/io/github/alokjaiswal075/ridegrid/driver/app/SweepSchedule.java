package io.github.alokjaiswal075.ridegrid.driver.app;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the sweeps every {@code ridegrid.driver.sweep-interval} (5 s). */
@Component
@ConditionalOnBooleanProperty(name = "ridegrid.driver.sweep-enabled", matchIfMissing = true)
public class SweepSchedule {

    private final Sweeps sweeps;

    public SweepSchedule(Sweeps sweeps) {
        this.sweeps = sweeps;
    }

    @Scheduled(fixedDelayString = "${ridegrid.driver.sweep-interval:5s}")
    public void sweep() {
        sweeps.sweepSilentDrivers();
        sweeps.releaseExpiredHolds();
    }
}
