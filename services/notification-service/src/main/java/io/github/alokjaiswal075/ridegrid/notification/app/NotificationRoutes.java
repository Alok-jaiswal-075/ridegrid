package io.github.alokjaiswal075.ridegrid.notification.app;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.contracts.OfferClosed;
import io.github.alokjaiswal075.ridegrid.contracts.OfferCreated;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Who hears about an event, under which SSE event name, with what data. A pure function, so the routing rules are
 * tested without Kafka or sockets.
 *
 * <ul>
 *   <li>Every {@code trip.*} event: the rider, and the driver once there is one, as {@code trip.updated}.</li>
 *   <li>{@code dispatch.offer-created}: the offered driver, as {@code offer.created}.</li>
 *   <li>{@code dispatch.offer-expired} and {@code -cancelled}: that driver, as {@code offer.closed}.</li>
 *   <li>{@code dispatch.driver-assigned} and {@code dispatch.failed}: nobody directly; trip-service turns them into
 *   trip events, which reach the rider in their final form.</li>
 * </ul>
 */
public final class NotificationRoutes {

    public static final String TRIP_UPDATED = "trip.updated";
    public static final String OFFER_CREATED = "offer.created";
    public static final String OFFER_CLOSED = "offer.closed";

    /** One SSE event for one user. */
    public record Delivery(UUID userId, String eventName, Object data) {
    }

    /** What a rider or driver sees when a trip changes; {@code event} is the trip event's type. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TripUpdate(String event, UUID tripId, String status, UUID riderId, UUID driverId, DriverInfo driver,
                             GeoPoint pickup, GeoPoint dropoff, Money fare, BigDecimal surgeMultiplier,
                             String cancelledBy, String cancelReason) {
    }

    public record OfferView(UUID offerId, UUID tripId, GeoPoint pickup, GeoPoint dropoff, Money fare,
                            int distanceMeters, Instant expiresAt) {
    }

    public record OfferClosedView(UUID offerId, UUID tripId, String reason) {
    }

    private NotificationRoutes() {
    }

    public static List<Delivery> route(EventEnvelope<?> envelope) {
        return switch (envelope.payload()) {
            case TripSnapshot trip -> toTripParticipants(envelope.eventType(), trip);
            case OfferCreated offer -> List.of(new Delivery(offer.driverId(), OFFER_CREATED, new OfferView(
                    offer.offerId(), offer.tripId(), offer.pickup(), offer.dropoff(), offer.fare(),
                    offer.distanceMeters(), offer.expiresAt())));
            case OfferClosed closed -> List.of(new Delivery(closed.driverId(), OFFER_CLOSED,
                    new OfferClosedView(closed.offerId(), closed.tripId(), closed.reason())));
            default -> List.of();
        };
    }

    private static List<Delivery> toTripParticipants(String eventType, TripSnapshot trip) {
        TripUpdate update = new TripUpdate(eventType, trip.tripId(), trip.status(), trip.riderId(), trip.driverId(),
                trip.driver(), trip.pickup(), trip.dropoff(), trip.fare(), trip.surgeMultiplier(), trip.cancelledBy(),
                trip.cancelReason());
        List<Delivery> deliveries = new ArrayList<>(2);
        deliveries.add(new Delivery(trip.riderId(), TRIP_UPDATED, update));
        if (trip.driverId() != null) {
            deliveries.add(new Delivery(trip.driverId(), TRIP_UPDATED, update));
        }
        return deliveries;
    }
}
