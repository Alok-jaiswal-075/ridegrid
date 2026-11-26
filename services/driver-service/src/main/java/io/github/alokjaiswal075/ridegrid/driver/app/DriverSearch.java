package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.config.DriverProperties;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.NearbyDriver;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** What dispatch asks driver-service before making an offer. */
@Service
public class DriverSearch {

    public static final String DRIVER_NOT_FOUND = "DRIVER_NOT_FOUND";

    private final LiveDriverStore live;
    private final DriverProfileRepository profiles;
    private final DriverProperties properties;

    public DriverSearch(LiveDriverStore live, DriverProfileRepository profiles, DriverProperties properties) {
        this.live = live;
        this.profiles = profiles;
        this.properties = properties;
    }

    /** Available drivers who pinged within the liveness window, nearest first. */
    public List<NearbyDriver> nearby(GeoPoint from, double radiusKm, int limit) {
        return live.nearby(from, (int) Math.round(radiusKm * 1000), limit, properties.staleAfter());
    }

    /** @throws ApiException 404 {@code DRIVER_NOT_FOUND} when the driver has no profile */
    @Transactional(readOnly = true)
    public DriverProfile profile(UUID driverId) {
        return profiles.findById(driverId)
                .orElseThrow(() -> ApiException.notFound(DRIVER_NOT_FOUND, "No driver profile for " + driverId));
    }
}
