package io.github.alokjaiswal075.ridegrid.dispatch.infra;

import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface OfferRepository extends JpaRepository<Offer, UUID> {

    /** Drivers this trip was already offered to, whatever the outcome: nobody is asked twice. */
    @Query("select o.driverId from Offer o where o.tripId = :tripId")
    Set<UUID> findDriverIdsByTripId(UUID tripId);

    /**
     * {@code SELECT ... FOR UPDATE}: whoever ends the offer holds its row, so an accept and the expiry sweep (which
     * skips locked rows) can never both end it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Offer o where o.id = :offerId")
    Optional<Offer> findByIdForUpdate(UUID offerId);

    /**
     * Open offers past their deadline, locked for this transaction. {@code SKIP LOCKED} passes over rows another
     * transaction holds: an offer being accepted right now, or one another instance's sweep already took.
     */
    @Query(value = """
            SELECT * FROM offers
            WHERE status = 'PENDING' AND expires_at < :now
            ORDER BY expires_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Offer> lockDueForExpiry(Instant now, int limit);

    /** A trip's open offer, locked like an accept would lock it (offers_one_pending_per_trip). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Offer> findFirstByTripIdAndStatus(UUID tripId, OfferStatus status);

    /** Served by offers_pending_driver_idx. */
    Optional<Offer> findFirstByDriverIdAndStatus(UUID driverId, OfferStatus status);
}
