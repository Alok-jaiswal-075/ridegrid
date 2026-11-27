package io.github.alokjaiswal075.ridegrid.dispatch.app;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the expiry sweep, then the retry sweep, every {@code ridegrid.dispatch.sweep-interval} (1 s). */
@Component
@ConditionalOnBooleanProperty(name = "ridegrid.dispatch.sweep-enabled", matchIfMissing = true)
public class SweepSchedule {

    private static final Logger log = LoggerFactory.getLogger(SweepSchedule.class);

    private final Sweeps sweeps;

    public SweepSchedule(Sweeps sweeps) {
        this.sweeps = sweeps;
    }

    @Scheduled(fixedDelayString = "${ridegrid.dispatch.sweep-interval:1s}")
    public void sweep() {
        try {
            sweeps.expireOffers();
            sweeps.retryJobs();
        } catch (RuntimeException e) {
            log.error("Dispatch sweep failed; it runs again on the next tick", e);
        }
    }
}
