package io.github.alokjaiswal075.ridegrid.trip.app;

import io.github.alokjaiswal075.ridegrid.security.Role;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Reading trips, for the people allowed to see them. */
@Service
public class TripQueries {

    public static final String TRIP_NOT_FOUND = "TRIP_NOT_FOUND";

    private static final List<TripStatus> ACTIVE =
            Arrays.stream(TripStatus.values()).filter(TripStatus::isActive).toList();

    private final TripRepository trips;

    public TripQueries(TripRepository trips) {
        this.trips = trips;
    }

    /**
     * @throws ApiException 404 {@code TRIP_NOT_FOUND} also for a trip that exists but isn't the caller's, so ids of
     *                      other people's trips can't be probed
     */
    @Transactional(readOnly = true)
    public Trip visibleTo(Caller caller, UUID tripId) {
        return trips.findById(tripId)
                .filter(trip -> caller.is(Role.ADMIN) || trip.isRider(caller.userId()) || trip.isDriver(caller.userId()))
                .orElseThrow(() -> ApiException.notFound(TRIP_NOT_FOUND, "No such trip"));
    }

    /** The caller's own trips, newest first: as the rider for a rider, as the driver for a driver. */
    @Transactional(readOnly = true)
    public Page<Trip> history(Caller caller, int page, int size) {
        PageRequest request = PageRequest.of(page, size);
        return caller.is(Role.DRIVER)
                ? trips.findByDriverIdOrderByRequestedAtDesc(caller.userId(), request)
                : trips.findByRiderIdOrderByRequestedAtDesc(caller.userId(), request);
    }

    /** For admins: trips in one status, or every active trip when no status is given. */
    @Transactional(readOnly = true)
    public Page<Trip> byStatus(TripStatus status, int page, int size) {
        List<TripStatus> statuses = status == null ? ACTIVE : List.of(status);
        return trips.findByStatusInOrderByRequestedAtDesc(statuses, PageRequest.of(page, size));
    }
}
