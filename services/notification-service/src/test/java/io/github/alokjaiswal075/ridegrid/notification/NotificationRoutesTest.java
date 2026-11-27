package io.github.alokjaiswal075.ridegrid.notification;

import io.github.alokjaiswal075.ridegrid.contracts.DispatchFailed;
import io.github.alokjaiswal075.ridegrid.contracts.DriverAssigned;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventPayload;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.contracts.OfferClosed;
import io.github.alokjaiswal075.ridegrid.contracts.OfferCreated;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.notification.app.NotificationRoutes;
import io.github.alokjaiswal075.ridegrid.notification.app.NotificationRoutes.Delivery;
import io.github.alokjaiswal075.ridegrid.notification.app.NotificationRoutes.OfferClosedView;
import io.github.alokjaiswal075.ridegrid.notification.app.NotificationRoutes.TripUpdate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationRoutesTest {

    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID RIDER = UUID.randomUUID();
    private static final UUID DRIVER = UUID.randomUUID();
    private static final UUID OFFER = UUID.randomUUID();
    private static final GeoPoint FROM = new GeoPoint(12.9756, 77.6050);
    private static final GeoPoint TO = new GeoPoint(12.9352, 77.6245);
    private static final DriverInfo RAVI = new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234");

    @Test
    void aNewTripIsToldToTheRiderOnly() {
        List<Delivery> deliveries = route(EventTypes.TRIP_REQUESTED, trip("REQUESTED", null, null));

        assertThat(deliveries).extracting(Delivery::userId).containsExactly(RIDER);
        assertThat(deliveries.getFirst().eventName()).isEqualTo("trip.updated");
        TripUpdate update = (TripUpdate) deliveries.getFirst().data();
        assertThat(update.event()).isEqualTo("trip.requested");
        assertThat(update.status()).isEqualTo("REQUESTED");
    }

    @Test
    void onceAssignedBothRiderAndDriverHearAboutTheTrip() {
        List<Delivery> deliveries = route(EventTypes.TRIP_DRIVER_ASSIGNED, trip("DRIVER_ASSIGNED", DRIVER, RAVI));

        assertThat(deliveries).extracting(Delivery::userId).containsExactly(RIDER, DRIVER);
        assertThat(((TripUpdate) deliveries.getFirst().data()).driver()).isEqualTo(RAVI);
    }

    @Test
    void anOfferGoesToTheOfferedDriverOnly() {
        List<Delivery> deliveries = route(EventTypes.DISPATCH_OFFER_CREATED, new OfferCreated(OFFER, TRIP, DRIVER,
                RIDER, FROM, TO, Money.inr(14_100), 640, Instant.now().plusSeconds(15)));

        assertThat(deliveries).singleElement().satisfies(delivery -> {
            assertThat(delivery.userId()).isEqualTo(DRIVER);
            assertThat(delivery.eventName()).isEqualTo("offer.created");
        });
    }

    @Test
    void anExpiredOrCancelledOfferClosesOnTheDriversScreen() {
        for (String type : List.of(EventTypes.DISPATCH_OFFER_EXPIRED, EventTypes.DISPATCH_OFFER_CANCELLED)) {
            List<Delivery> deliveries = route(type, new OfferClosed(OFFER, TRIP, DRIVER, "EXPIRED"));

            assertThat(deliveries).singleElement().satisfies(delivery -> {
                assertThat(delivery.userId()).isEqualTo(DRIVER);
                assertThat(delivery.eventName()).isEqualTo("offer.closed");
                assertThat(((OfferClosedView) delivery.data()).reason()).isEqualTo("EXPIRED");
            });
        }
    }

    @Test
    void dispatchOutcomesReachUsersThroughTripEventsInstead() {
        assertThat(route(EventTypes.DISPATCH_DRIVER_ASSIGNED,
                new DriverAssigned(TRIP, RIDER, OFFER, DRIVER, RAVI))).isEmpty();
        assertThat(route(EventTypes.DISPATCH_FAILED, new DispatchFailed(TRIP, RIDER, "MAX_ATTEMPTS"))).isEmpty();
    }

    private static List<Delivery> route(String type, EventPayload payload) {
        return NotificationRoutes.route(EventEnvelope.create(type, TRIP.toString(), payload, Instant.now()));
    }

    private static TripSnapshot trip(String status, UUID driverId, DriverInfo driver) {
        return new TripSnapshot(TRIP, RIDER, driverId, status, FROM, TO, Money.inr(14_100), new BigDecimal("1.00"),
                driver, null, null);
    }
}
