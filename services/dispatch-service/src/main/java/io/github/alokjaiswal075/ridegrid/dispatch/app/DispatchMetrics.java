package io.github.alokjaiswal075.ridegrid.dispatch.app;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dispatch's own numbers, the ones the dashboard and the load test report:
 * <ul>
 *   <li>{@code ridegrid_dispatch_time_to_assign_seconds}: from the rider's request to a driver accepting, with
 *   histogram buckets for p50 and p95.</li>
 *   <li>{@code ridegrid_offers_total{outcome}}: how offers end (accepted, declined, expired, cancelled, hold_lost),
 *   which shows whether drivers are answering.</li>
 * </ul>
 */
@Component
public class DispatchMetrics {

    /** How an offer ended. */
    public enum OfferOutcome { ACCEPTED, DECLINED, EXPIRED, CANCELLED, HOLD_LOST }

    private final MeterRegistry registry;
    private final Timer timeToAssign;
    private final Map<OfferOutcome, Counter> offers = new ConcurrentHashMap<>();

    public DispatchMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.timeToAssign = Timer.builder("ridegrid.dispatch.time.to.assign")
                .description("From the rider's trip request to a driver accepting the offer")
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(100))
                .maximumExpectedValue(Duration.ofMinutes(2))
                .register(registry);
    }

    public void assigned(Duration sinceRequested) {
        timeToAssign.record(sinceRequested);
    }

    public void offerEnded(OfferOutcome outcome) {
        offers.computeIfAbsent(outcome, key -> Counter.builder("ridegrid.offers")
                .description("Offers by how they ended")
                .tag("outcome", key.name().toLowerCase(Locale.ROOT))
                .register(registry)).increment();
    }
}
