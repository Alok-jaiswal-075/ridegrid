package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.OnlineDriver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** The admin's view of supply: every driver on the map, with their name. */
@Service
public class DriverOverview {

    /** One driver on the admin map; {@code name} is null for a driver without a profile. */
    public record Entry(OnlineDriver driver, String name) {
    }

    private final LiveDriverStore live;
    private final DriverProfileRepository profiles;

    public DriverOverview(LiveDriverStore live, DriverProfileRepository profiles) {
        this.live = live;
        this.profiles = profiles;
    }

    @Transactional(readOnly = true)
    public List<Entry> onlineDrivers() {
        List<OnlineDriver> online = live.onlineDrivers();
        List<UUID> ids = online.stream().map(OnlineDriver::driverId).toList();
        Map<UUID, String> names = profiles.findAllById(ids).stream()
                .collect(Collectors.toMap(DriverProfile::id, DriverProfile::displayName));
        return online.stream().map(driver -> new Entry(driver, names.get(driver.driverId()))).toList();
    }

}
