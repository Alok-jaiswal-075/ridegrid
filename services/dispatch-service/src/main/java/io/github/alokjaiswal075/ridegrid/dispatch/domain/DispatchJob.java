package io.github.alokjaiswal075.ridegrid.dispatch.domain;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The search for one trip's driver. While SEARCHING, {@code nextAttemptAt} says when the next search round may run:
 * after a retry delay, or after a short claim taken by the worker about to run it, so two workers don't search for
 * the same trip at once. The version column catches the rare case where they still do.
 */
@Entity
@Table(name = "dispatch_jobs")
public class DispatchJob {

    @Id
    @Column(name = "trip_id")
    private UUID tripId;

    @Column(name = "rider_id", nullable = false)
    private UUID riderId;

    @Column(name = "pickup_lat", nullable = false)
    private double pickupLat;

    @Column(name = "pickup_lng", nullable = false)
    private double pickupLng;

    @Column(name = "dropoff_lat", nullable = false)
    private double dropoffLat;

    @Column(name = "dropoff_lng", nullable = false)
    private double dropoffLng;

    @Column(name = "fare_amount", nullable = false)
    private long fareAmount;

    @Column(name = "fare_currency", nullable = false, length = 3)
    private String fareCurrency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private JobStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    /** For JPA only. */
    protected DispatchJob() {
    }

    /**
     * A new search, claimed by the worker that will run its first round.
     *
     * @param requestedAt when the rider requested the trip, for measuring how long they waited for a driver
     */
    public static DispatchJob start(UUID tripId, UUID riderId, GeoPoint pickup, GeoPoint dropoff, Money fare,
                                    Instant requestedAt, Instant now, Instant claimedUntil) {
        DispatchJob job = new DispatchJob();
        job.tripId = Objects.requireNonNull(tripId, "tripId");
        job.riderId = Objects.requireNonNull(riderId, "riderId");
        job.pickupLat = pickup.lat();
        job.pickupLng = pickup.lng();
        job.dropoffLat = dropoff.lat();
        job.dropoffLng = dropoff.lng();
        job.fareAmount = fare.amount();
        job.fareCurrency = fare.currency();
        job.status = JobStatus.SEARCHING;
        job.attempts = 0;
        job.nextAttemptAt = claimedUntil;
        job.requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
        job.createdAt = now;
        job.updatedAt = now;
        return job;
    }

    /** Reserves the next round for one worker until {@code until}. */
    public void claim(Instant until, Instant now) {
        require(JobStatus.SEARCHING, "be claimed");
        this.nextAttemptAt = until;
        this.updatedAt = now;
    }

    /** A round held a driver and made an offer. */
    public void offerMade(Instant now) {
        require(JobStatus.SEARCHING, "make an offer");
        this.attempts++;
        this.status = JobStatus.OFFERING;
        this.nextAttemptAt = null;
        this.updatedAt = now;
    }

    /** A round found nobody to hold; the next one may run at {@code retryAt}. */
    public void nobodyFound(Instant retryAt, Instant now) {
        require(JobStatus.SEARCHING, "record an empty round");
        this.attempts++;
        this.nextAttemptAt = retryAt;
        this.updatedAt = now;
    }

    /** The offer was declined or expired: search again, claimed by the worker that will run the round. */
    public void offerEnded(Instant claimedUntil, Instant now) {
        require(JobStatus.OFFERING, "go back to searching");
        this.status = JobStatus.SEARCHING;
        this.nextAttemptAt = claimedUntil;
        this.updatedAt = now;
    }

    public void assigned(Instant now) {
        require(JobStatus.OFFERING, "be assigned");
        this.status = JobStatus.ASSIGNED;
        this.nextAttemptAt = null;
        this.updatedAt = now;
    }

    public void failed(Instant now) {
        require(JobStatus.SEARCHING, "fail");
        this.status = JobStatus.FAILED;
        this.nextAttemptAt = null;
        this.updatedAt = now;
    }

    /** @return false if the job had already ended, which a cancellation then leaves alone */
    public boolean cancel(Instant now) {
        if (status.isTerminal()) {
            return false;
        }
        this.status = JobStatus.CANCELLED;
        this.nextAttemptAt = null;
        this.updatedAt = now;
        return true;
    }

    /** How long this trip has been waiting for a driver. */
    public Duration age(Instant now) {
        return Duration.between(createdAt, now);
    }

    private void require(JobStatus expected, String action) {
        if (status != expected) {
            throw new IllegalStateException("Dispatch job " + tripId + " can't " + action + " while " + status);
        }
    }

    public UUID tripId() {
        return tripId;
    }

    public UUID riderId() {
        return riderId;
    }

    public GeoPoint pickup() {
        return new GeoPoint(pickupLat, pickupLng);
    }

    public GeoPoint dropoff() {
        return new GeoPoint(dropoffLat, dropoffLng);
    }

    public Money fare() {
        return new Money(fareAmount, fareCurrency);
    }

    public JobStatus status() {
        return status;
    }

    public int attempts() {
        return attempts;
    }

    public Instant nextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant requestedAt() {
        return requestedAt;
    }

    public long version() {
        return version;
    }
}
