package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.security.Role;
import io.github.alokjaiswal075.ridegrid.trip.app.DispatchResults;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.TripProgress;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class TripHistoryIT extends TripIntegrationTest {

    private static final GeoPoint FROM = new GeoPoint(12.9756, 77.6050);
    private static final GeoPoint TO = new GeoPoint(12.9352, 77.6245);

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRequests requests;

    @Autowired
    TripProgress progress;

    @Autowired
    DispatchResults results;

    @Autowired
    Quotes quotes;

    @Autowired
    TripRepository trips;

    private final UUID rider = UUID.randomUUID();
    private final UUID driver = UUID.randomUUID();
    private final List<UUID> tripIds = new ArrayList<>();

    @BeforeEach
    void threeTripsTheLastOneActive() {
        trips.deleteAll();
        tripIds.clear();
        Caller asRider = new Caller(rider, Role.RIDER, "Asha");
        for (int i = 0; i < 3; i++) {
            UUID tripId = requests.request(rider, "key-" + i, quotes.quote(rider, FROM, TO).quoteId()).trip().id();
            tripIds.add(tripId);
            if (i == 0) {
                results.apply(EventEnvelope.create(EventTypes.DISPATCH_DRIVER_ASSIGNED, tripId.toString(),
                        new DriverAssigned(tripId, rider, UUID.randomUUID(), driver,
                                new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234")), Instant.now()));
            }
            if (i < 2) {
                progress.cancel(asRider, tripId, null);
            }
        }
    }

    @Test
    void aRiderPagesThroughTheirTripsNewestFirst() throws Exception {
        mvc.perform(get("/api/trips").param("size", "2").with(TestJwts.rider(rider)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.items[*].id", contains(tripIds.get(2).toString(), tripIds.get(1).toString())));
        mvc.perform(get("/api/trips").param("size", "2").param("page", "1").with(TestJwts.rider(rider)))
                .andExpect(jsonPath("$.items[*].id", contains(tripIds.get(0).toString())));
    }

    @Test
    void aDriverSeesTheTripsTheyWereAssigned() throws Exception {
        mvc.perform(get("/api/trips").with(TestJwts.driver(driver)))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].id").value(tripIds.get(0).toString()));
    }

    @Test
    void someoneElseSeesNone() throws Exception {
        mvc.perform(get("/api/trips").with(TestJwts.rider(UUID.randomUUID())))
                .andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void anAdminSeesActiveTripsOrOneStatus() throws Exception {
        var admin = TestJwts.as(UUID.randomUUID(), "ADMIN", "Admin");

        mvc.perform(get("/api/admin/trips").with(admin))
                .andExpect(jsonPath("$.items[*].id", contains(tripIds.get(2).toString())));
        mvc.perform(get("/api/admin/trips").param("status", "CANCELLED").with(admin))
                .andExpect(jsonPath("$.totalItems").value(2));
        mvc.perform(get("/api/admin/trips").with(TestJwts.rider(rider))).andExpect(status().isForbidden());
    }

    @Test
    void anOversizedPageIsRefused() throws Exception {
        mvc.perform(get("/api/trips").param("size", "500").with(TestJwts.rider(rider)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }
}
