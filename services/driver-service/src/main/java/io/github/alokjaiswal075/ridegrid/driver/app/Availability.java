package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.PingResult;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** A driver going online, sending location pings, and going offline. */
@Service
public class Availability {

    public static final String PROFILE_REQUIRED = "PROFILE_REQUIRED";
    public static final String NOT_ONLINE = "NOT_ONLINE";

    private final DriverProfileRepository profiles;
    private final LiveDriverStore live;

    public Availability(DriverProfileRepository profiles, LiveDriverStore live) {
        this.profiles = profiles;
        this.live = live;
    }

    /** @throws ApiException 409 {@code PROFILE_REQUIRED} until the driver has saved a vehicle */
    public DriverState goOnline(UUID driverId, GeoPoint position) {
        if (!profiles.existsById(driverId)) {
            throw ApiException.conflict(PROFILE_REQUIRED, "Save your vehicle profile before going online");
        }
        live.online(driverId, position);
        return live.state(driverId);
    }

    /** @throws ApiException 409 {@code NOT_ONLINE} if the driver is offline, for example after going silent */
    public void ping(UUID driverId, GeoPoint position) {
        if (live.ping(driverId, position) == PingResult.OFFLINE) {
            throw ApiException.conflict(NOT_ONLINE, "You are offline; go online again to receive trips");
        }
    }

    public DriverState goOffline(UUID driverId) {
        live.offline(driverId);
        return live.state(driverId);
    }
}
