package io.github.alokjaiswal075.ridegrid.dispatch.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One trip offered to one driver until {@code expiresAt}. It ends exactly once: accepted, declined, expired or
 * cancelled. Whoever ends it holds the row lock (accept takes FOR UPDATE, the expiry sweep FOR UPDATE SKIP LOCKED),
 * so an accept and an expiry can't both win.
 */
@Entity
@Table(name = "offers")
public class Offer {

    @Id
    private UUID id;

    @Column(name = "trip_id", nullable = false)
    private UUID tripId;

    @Column(name = "driver_id", nullable = false)
    private UUID driverId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private OfferStatus status;

    @Column(name = "distance_meters", nullable = false)
    private int distanceMeters;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    /** For JPA only. */
    protected Offer() {
    }

    /** @param offerId chosen before the offer exists, because the driver is held for it first */
    public static Offer open(UUID offerId, UUID tripId, UUID driverId, int distanceMeters, Instant now,
                             Instant expiresAt) {
        Offer offer = new Offer();
        offer.id = Objects.requireNonNull(offerId, "offerId");
        offer.tripId = Objects.requireNonNull(tripId, "tripId");
        offer.driverId = Objects.requireNonNull(driverId, "driverId");
        offer.status = OfferStatus.PENDING;
        offer.distanceMeters = distanceMeters;
        offer.createdAt = now;
        offer.expiresAt = expiresAt;
        return offer;
    }

    /** Pending and inside its time limit. */
    public boolean isOpenAt(Instant now) {
        return status == OfferStatus.PENDING && now.isBefore(expiresAt);
    }

    public void accept(Instant now) {
        end(OfferStatus.ACCEPTED, now);
    }

    public void decline(Instant now) {
        end(OfferStatus.DECLINED, now);
    }

    public void expire(Instant now) {
        end(OfferStatus.EXPIRED, now);
    }

    public void cancel(Instant now) {
        end(OfferStatus.CANCELLED, now);
    }

    private void end(OfferStatus outcome, Instant now) {
        if (status != OfferStatus.PENDING) {
            throw new IllegalStateException("Offer " + id + " already ended as " + status);
        }
        this.status = outcome;
        this.respondedAt = now;
    }

    public UUID id() {
        return id;
    }

    public UUID tripId() {
        return tripId;
    }

    public UUID driverId() {
        return driverId;
    }

    public OfferStatus status() {
        return status;
    }

    public int distanceMeters() {
        return distanceMeters;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant respondedAt() {
        return respondedAt;
    }
}
