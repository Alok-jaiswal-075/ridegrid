package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.security.Role;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.TripProgress;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ridegrid_trips_total{event}: what committed, and nothing that rolled back. */
class TripMetricsIT extends TripIntegrationTest {

    private static final GeoPoint FROM = new GeoPoint(12.9756, 77.6050);
    private static final GeoPoint TO = new GeoPoint(12.9352, 77.6245);

    @Autowired
    MeterRegistry registry;

    @Autowired
    TripRequests requests;

    @Autowired
    TripProgress progress;

    @Autowired
    Quotes quotes;

    @Test
    void committedChangesAreCountedByEvent() {
        double requested = count("trip.requested");
        double cancelled = count("trip.cancelled");
        UUID rider = UUID.randomUUID();

        UUID tripId = requests.request(rider, "key-1", quotes.quote(rider, FROM, TO).quoteId()).trip().id();
        progress.cancel(new Caller(rider, Role.RIDER, "Asha"), tripId, null);

        assertThat(count("trip.requested")).isEqualTo(requested + 1);
        assertThat(count("trip.cancelled")).isEqualTo(cancelled + 1);
    }

    @Test
    void aRefusedRequestIsNotCounted() {
        UUID rider = UUID.randomUUID();
        requests.request(rider, "key-1", quotes.quote(rider, FROM, TO).quoteId());
        double requested = count("trip.requested");

        assertThatThrownBy(() -> requests.request(rider, "key-2", quotes.quote(rider, TO, FROM).quoteId()))
                .isInstanceOf(ApiException.class);

        assertThat(count("trip.requested")).as("the second trip rolled back").isEqualTo(requested);
    }

    @Test
    void everyEventIsReportedFromStartupSoTheFirstOneCounts() {
        assertThat(registry.find("ridegrid.trips").counters())
                .map(counter -> counter.getId().getTag("event"))
                .containsExactlyInAnyOrder("trip.requested", "trip.driver-assigned", "trip.driver-arrived",
                        "trip.started", "trip.completed", "trip.cancelled", "trip.unfulfilled");
    }

    private double count(String event) {
        Counter counter = registry.find("ridegrid.trips").tag("event", event).counter();
        return counter == null ? 0 : counter.count();
    }
}
