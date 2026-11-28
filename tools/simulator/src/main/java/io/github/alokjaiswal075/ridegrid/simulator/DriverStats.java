package io.github.alokjaiswal075.ridegrid.simulator;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** What the drivers did, added up across all of them. Every driver writes to it, so its counters are thread-safe. */
public final class DriverStats {

    final LongAdder offers = new LongAdder();
    final LongAdder accepted = new LongAdder();
    final LongAdder declined = new LongAdder();
    /** Accepted or declined after the offer had already closed (expired or cancelled) */
    final LongAdder answeredTooLate = new LongAdder();
    /** Closed before the driver answered */
    final LongAdder closedUnanswered = new LongAdder();
    final LongAdder tripsCompleted = new LongAdder();
    /** A trip that was cancelled or ended while the driver was on the way or driving */
    final LongAdder tripsEndedEarly = new LongAdder();
    /** Pings refused with NOT_ONLINE (the driver had been taken off the map), followed by going online again */
    final LongAdder wentOnlineAgain = new LongAdder();
    /** Calls that failed in a way the driver didn't expect; each is also logged */
    final LongAdder failedCalls = new LongAdder();

    private final Map<String, LongAdder> offersByTrip = new ConcurrentHashMap<>();

    void offerReceived(String tripId) {
        offers.increment();
        offersByTrip.computeIfAbsent(tripId, id -> new LongAdder()).increment();
    }

    /** How many offers drivers received for this trip */
    public int offersFor(String tripId) {
        LongAdder count = offersByTrip.get(tripId);
        return count == null ? 0 : count.intValue();
    }

    public String summary() {
        return "%d offers: %d accepted, %d declined, %d answered too late, %d closed before an answer. "
                .formatted(offers.sum(), accepted.sum(), declined.sum(), answeredTooLate.sum(), closedUnanswered.sum())
                + "%d trips completed, %d ended early. %d times back online, %d failed calls"
                .formatted(tripsCompleted.sum(), tripsEndedEarly.sum(), wentOnlineAgain.sum(), failedCalls.sum());
    }
}
