package io.github.alokjaiswal075.ridegrid.dispatch.infra;

import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Set;
import java.util.UUID;

public interface OfferRepository extends JpaRepository<Offer, UUID> {

    /** Drivers this trip was already offered to, whatever the outcome: nobody is asked twice. */
    @Query("select o.driverId from Offer o where o.tripId = :tripId")
    Set<UUID> findDriverIdsByTripId(UUID tripId);
}
