package io.github.alokjaiswal075.ridegrid.trip.domain;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One ride, from request to its end. The entity is the state machine: every change goes through a method that checks
 * the move is legal, so no caller can put a trip into a state it can't reach.
 */
@Entity
@Table(name = "trips")
public class Trip {

    @Id
    private UUID id;

    @Column(name = "rider_id", nullable = false)
    private UUID riderId;

    @Column(name = "driver_id")
    private UUID driverId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TripStatus status;

    @Column(name = "pickup_lat", nullable = false)
    private double pickupLat;

    @Column(name = "pickup_lng", nullable = false)
    private double pickupLng;

    @Column(name = "dropoff_lat", nullable = false)
    private double dropoffLat;

    @Column(name = "dropoff_lng", nullable = false)
    private double dropoffLng;

    @Column(name = "distance_meters", nullable = false)
    private int distanceMeters;

    @Column(name = "duration_seconds", nullable = false)
    private int durationSeconds;

    @Column(name = "fare_amount", nullable = false)
    private long fareAmount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "surge_multiplier", nullable = false, precision = 3, scale = 2)
    private BigDecimal surgeMultiplier;

    @Column(name = "driver_name", length = 80)
    private String driverName;

    @Column(name = "vehicle_summary", length = 120)
    private String vehicleSummary;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "assigned_at")
    private Instant assignedAt;

    @Column(name = "arrived_at")
    private Instant arrivedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "cancel_reason", length = 200)
    private String cancelReason;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancelled_by", length = 10)
    private CancelledBy cancelledBy;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For JPA only. */
    protected Trip() {
    }

    /** A new trip at the fare the rider was quoted. */
    public static Trip request(UUID riderId, GeoPoint pickup, GeoPoint dropoff, int distanceMeters,
                               int durationSeconds, Money fare, BigDecimal surgeMultiplier, Instant now) {
        Trip trip = new Trip();
        trip.id = UUID.randomUUID();
        trip.riderId = Objects.requireNonNull(riderId, "riderId");
        trip.status = TripStatus.REQUESTED;
        trip.pickupLat = pickup.lat();
        trip.pickupLng = pickup.lng();
        trip.dropoffLat = dropoff.lat();
        trip.dropoffLng = dropoff.lng();
        trip.distanceMeters = distanceMeters;
        trip.durationSeconds = durationSeconds;
        trip.fareAmount = fare.amount();
        trip.currency = fare.currency();
        trip.surgeMultiplier = Objects.requireNonNull(surgeMultiplier, "surgeMultiplier");
        trip.requestedAt = now;
        trip.createdAt = now;
        trip.updatedAt = now;
        return trip;
    }

    public UUID id() {
        return id;
    }

    public UUID riderId() {
        return riderId;
    }

    public UUID driverId() {
        return driverId;
    }

    public TripStatus status() {
        return status;
    }

    public GeoPoint pickup() {
        return new GeoPoint(pickupLat, pickupLng);
    }

    public GeoPoint dropoff() {
        return new GeoPoint(dropoffLat, dropoffLng);
    }

    public int distanceMeters() {
        return distanceMeters;
    }

    public int durationSeconds() {
        return durationSeconds;
    }

    public Money fare() {
        return new Money(fareAmount, currency);
    }

    public BigDecimal surgeMultiplier() {
        return surgeMultiplier;
    }

    public String driverName() {
        return driverName;
    }

    public String vehicleSummary() {
        return vehicleSummary;
    }

    public Instant requestedAt() {
        return requestedAt;
    }

    public Instant assignedAt() {
        return assignedAt;
    }

    public Instant arrivedAt() {
        return arrivedAt;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public Instant completedAt() {
        return completedAt;
    }

    public Instant endedAt() {
        return endedAt;
    }

    public String cancelReason() {
        return cancelReason;
    }

    public CancelledBy cancelledBy() {
        return cancelledBy;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }
}
