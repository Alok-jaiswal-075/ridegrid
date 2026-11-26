package io.github.alokjaiswal075.ridegrid.trip.infra;

import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TripRepository extends JpaRepository<Trip, UUID> {

    /** Served by trips_rider_history_idx (rider_id, requested_at DESC). */
    Page<Trip> findByRiderIdOrderByRequestedAtDesc(UUID riderId, Pageable page);

    /** Served by trips_driver_history_idx (driver_id, requested_at DESC). */
    Page<Trip> findByDriverIdOrderByRequestedAtDesc(UUID driverId, Pageable page);

    Page<Trip> findByStatusInOrderByRequestedAtDesc(Collection<TripStatus> statuses, Pageable page);

    /** Trips sitting in one of these statuses since before the cutoff, oldest first (trips_status_updated_idx). */
    @Query("select t.id from Trip t where t.status in :statuses and t.updatedAt < :cutoff order by t.updatedAt")
    List<UUID> findIdsStuckSince(Collection<TripStatus> statuses, Instant cutoff, Pageable page);
}
