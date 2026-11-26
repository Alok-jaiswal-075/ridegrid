package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.trip.app.DispatchResults;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The driver and rider moving a trip over HTTP, with an event for each step, in order. */
@AutoConfigureMockMvc
class TripProgressIT extends TripIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TripRequests requests;

    @Autowired
    DispatchResults results;

    @Autowired
    Quotes quotes;

    @Autowired
    TripRepository trips;

    @Autowired
    JdbcClient jdbc;

    private final UUID rider = UUID.randomUUID();
    private final UUID driver = UUID.randomUUID();
    private UUID tripId;

    @BeforeEach
    void aRequestedTrip() {
        trips.deleteAll();
        UUID quote = quotes.quote(rider, new GeoPoint(12.9756, 77.6050), new GeoPoint(12.9352, 77.6245)).quoteId();
        tripId = requests.request(rider, UUID.randomUUID().toString(), quote).trip().id();
    }

    @Test
    void theDriverTakesTheTripFromPickupToDropOff() throws Exception {
        assignDriver();

        move("arrived", TestJwts.driver(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRIVER_ARRIVED"))
                .andExpect(jsonPath("$.arrivedAt").isNotEmpty());
        move("start", TestJwts.driver(driver)).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        move("complete", TestJwts.driver(driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.driver.name").value("Ravi"));

        assertThat(jdbc.sql("SELECT event_type FROM outbox_events WHERE aggregate_id = ? ORDER BY position")
                .param(tripId.toString()).query(String.class).list())
                .containsExactly(EventTypes.TRIP_REQUESTED, EventTypes.TRIP_DRIVER_ASSIGNED,
                        EventTypes.TRIP_DRIVER_ARRIVED, EventTypes.TRIP_STARTED, EventTypes.TRIP_COMPLETED);
    }

    @Test
    void theRiderCancelsWhileWaitingForADriver() throws Exception {
        mvc.perform(post("/api/trips/{id}/cancel", tripId).with(TestJwts.rider(rider))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\": \"plans changed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelledBy").value("RIDER"))
                .andExpect(jsonPath("$.cancelReason").value("plans changed"));

        assertThat(lastEvent()).isEqualTo(EventTypes.TRIP_CANCELLED);
    }

    @Test
    void theDriverCanCancelOnceAssignedWithoutAReason() throws Exception {
        assignDriver();

        move("cancel", TestJwts.driver(driver))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelledBy").value("DRIVER"));
    }

    @Test
    void nobodyCancelsARideInProgress() throws Exception {
        assignDriver();
        move("arrived", TestJwts.driver(driver));
        move("start", TestJwts.driver(driver));

        move("cancel", TestJwts.rider(rider))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRIP_TRANSITION"));
    }

    @Test
    void stepsOutOfOrderAreRefused() throws Exception {
        assignDriver();

        move("complete", TestJwts.driver(driver))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRIP_TRANSITION"));
    }

    @Test
    void anotherDriverCannotTouchTheTrip() throws Exception {
        assignDriver();

        move("arrived", TestJwts.driver(UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void ridersDoNotReportDriverSteps() throws Exception {
        assignDriver();

        move("arrived", TestJwts.rider(rider)).andExpect(status().isForbidden());
    }

    @Test
    void anOverlongReasonIsRefused() throws Exception {
        mvc.perform(post("/api/trips/{id}/cancel", tripId).with(TestJwts.rider(rider))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"%s\"}".formatted("x".repeat(201))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }

    private void assignDriver() {
        results.apply(EventEnvelope.create(EventTypes.DISPATCH_DRIVER_ASSIGNED, tripId.toString(),
                new DriverAssigned(tripId, rider, UUID.randomUUID(), driver,
                        new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234")), Instant.now()));
    }

    private ResultActions move(String step, RequestPostProcessor caller) throws Exception {
        return mvc.perform(post("/api/trips/{id}/" + step, tripId).with(caller));
    }

    private String lastEvent() {
        return jdbc.sql("SELECT event_type FROM outbox_events WHERE aggregate_id = ? ORDER BY position DESC LIMIT 1")
                .param(tripId.toString()).query(String.class).single();
    }
}
