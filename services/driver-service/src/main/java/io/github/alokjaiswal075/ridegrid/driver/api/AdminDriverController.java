package io.github.alokjaiswal075.ridegrid.driver.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverOverview;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/drivers")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDriverController {

    private final DriverOverview overview;

    public AdminDriverController(DriverOverview overview) {
        this.overview = overview;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AdminDriverView(UUID driverId, String name, double lat, double lng, DriverStatus state,
                                  UUID tripId, Instant lastSeenAt) {

        static AdminDriverView from(DriverOverview.Entry entry) {
            var driver = entry.driver();
            return new AdminDriverView(driver.driverId(), entry.name(), driver.position().lat(),
                    driver.position().lng(), driver.state().status(), driver.state().tripId(), driver.lastSeenAt());
        }
    }

    /** Every driver on the map. */
    @GetMapping
    public List<AdminDriverView> onlineDrivers() {
        return overview.onlineDrivers().stream().map(AdminDriverView::from).toList();
    }
}
