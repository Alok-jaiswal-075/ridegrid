package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.dispatch.FakeDriverClient.State;
import io.github.alokjaiswal075.ridegrid.dispatch.app.Matching;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.JobStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.OfferRepository;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static io.github.alokjaiswal075.ridegrid.dispatch.DispatchTestSupport.PICKUP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A driver accepting or declining over HTTP, and what each answer does to the trip's search. */
@AutoConfigureMockMvc
class OfferResponsesIT extends DispatchIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Matching matching;

    @Autowired
    FakeDriverClient drivers;

    @Autowired
    DispatchJobRepository jobs;

    @Autowired
    OfferRepository offers;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventCodec codec;

    private DispatchTestSupport support;
    private UUID nearest;
    private UUID next;
    private DispatchJob job;
    private Offer offer;

    @BeforeEach
    void anOpenOfferToTheNearestDriver() {
        support = new DispatchTestSupport(jobs, offers, jdbc);
        support.clean();
        drivers.reset();
        nearest = drivers.addDriverNorthOf(PICKUP, 0.4);
        next = drivers.addDriverNorthOf(PICKUP, 0.9);
        job = support.searchingJob();
        matching.runRound(job.tripId());
        offer = offers.findAll().getFirst();
        assertThat(offer.driverId()).isEqualTo(nearest);
    }

    @Test
    void acceptingAssignsTheDriverAndTellsTheTrip() throws Exception {
        answer("accept", nearest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.tripId").value(job.tripId().toString()));

        assertThat(jobs.findById(job.tripId()).orElseThrow().status()).isEqualTo(JobStatus.ASSIGNED);
        assertThat(drivers.state(nearest)).isEqualTo(State.ON_TRIP);
        DriverAssigned assigned = (DriverAssigned) codec.decode(
                support.lastEventPayload(job.tripId(), EventTypes.DISPATCH_DRIVER_ASSIGNED)).orElseThrow().payload();
        assertThat(assigned.driverId()).isEqualTo(nearest);
        assertThat(assigned.riderId()).isEqualTo(job.riderId());
        assertThat(assigned.driver().vehicle()).isEqualTo("White Maruti Dzire · KA01AB1234");
    }

    @Test
    void onlyTheOfferedDriverCanAnswer() throws Exception {
        answer("accept", next)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OFFER_NOT_FOUND"));
    }

    @Test
    void anOfferPastItsDeadlineCannotBeAccepted() throws Exception {
        jdbc.sql("UPDATE offers SET expires_at = now() - interval '1 second' WHERE id = ?").param(offer.id())
                .update();

        answer("accept", nearest)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFER_CLOSED"));
        assertThat(drivers.state(nearest)).as("the expiry sweep, not accept, ends it").isEqualTo(State.HELD);
    }

    @Test
    void acceptingAfterTheHoldWasLostClosesTheOfferAndAsksTheNextDriver() throws Exception {
        drivers.loseHold(nearest);

        answer("accept", nearest)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFER_CLOSED"));

        assertThat(offers.findById(offer.id()).orElseThrow().status()).isEqualTo(OfferStatus.EXPIRED);
        assertThat(support.eventTypes(job.tripId())).contains(EventTypes.DISPATCH_OFFER_EXPIRED);
        assertThat(drivers.state(next)).as("the next round held the next driver").isEqualTo(State.HELD);
    }

    @Test
    void decliningFreesTheDriverAndOffersTheTripToTheNextOne() throws Exception {
        answer("decline", nearest).andExpect(status().isNoContent());

        assertThat(offers.findById(offer.id()).orElseThrow().status()).isEqualTo(OfferStatus.DECLINED);
        assertThat(drivers.state(nearest)).isEqualTo(State.AVAILABLE);
        assertThat(offers.findAll()).filteredOn(o -> o.status() == OfferStatus.PENDING)
                .extracting(Offer::driverId).containsExactly(next);
        assertThat(jobs.findById(job.tripId()).orElseThrow().attempts()).isEqualTo(2);
    }

    @Test
    void anOfferEndsOnce() throws Exception {
        answer("decline", nearest).andExpect(status().isNoContent());

        answer("decline", nearest).andExpect(status().isConflict());
        answer("accept", nearest).andExpect(status().isConflict());
    }

    @Test
    void aReconnectingDriverFindsTheirOpenOffer() throws Exception {
        mvc.perform(get("/api/dispatch/offers/current").with(TestJwts.driver(nearest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offerId").value(offer.id().toString()))
                .andExpect(jsonPath("$.fare.amount").value(14_100))
                .andExpect(jsonPath("$.dropoff.lat").value(DispatchTestSupport.DROPOFF.lat()));
        mvc.perform(get("/api/dispatch/offers/current").with(TestJwts.driver(next)))
                .andExpect(status().isNotFound());
    }

    @Test
    void whenDriverServiceIsDownTheAcceptCanBeRetried() throws Exception {
        drivers.setDown(true);

        answer("accept", nearest)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DRIVER_SERVICE_UNAVAILABLE"));
        drivers.setDown(false);

        assertThat(offers.findById(offer.id()).orElseThrow().status()).isEqualTo(OfferStatus.PENDING);
        answer("accept", nearest).andExpect(status().isOk());
    }

    @Test
    void ridersDoNotAnswerOffers() throws Exception {
        mvc.perform(post("/api/dispatch/offers/{id}/accept", offer.id()).with(TestJwts.rider(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    private ResultActions answer(String what, UUID asDriver) throws Exception {
        return mvc.perform(post("/api/dispatch/offers/{id}/" + what, offer.id()).with(TestJwts.driver(asDriver)));
    }
}
