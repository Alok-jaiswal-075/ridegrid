package io.github.alokjaiswal075.ridegrid.driver.api;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverSearch;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.NearbyDriver;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * The service-to-service API dispatch uses. {@code /internal/**} only accepts the shared X-Internal-Token, and the
 * gateway never routes it.
 */
@RestController
@RequestMapping("/internal/drivers")
public class InternalDriverController {

    private final DriverSearch search;

    public InternalDriverController(DriverSearch search) {
        this.search = search;
    }

    public record NearbyResponse(UUID driverId, double lat, double lng, int distanceMeters) {

        static NearbyResponse from(NearbyDriver driver) {
            return new NearbyResponse(driver.driverId(), driver.position().lat(), driver.position().lng(),
                    driver.distanceMeters());
        }
    }

    public record DriverDetails(UUID driverId, String displayName, VehicleDetails vehicle) {
    }

    public record VehicleDetails(String make, String model, String color, String plate, String summary) {
    }

    @GetMapping("/nearby")
    public List<NearbyResponse> nearby(
            @RequestParam @DecimalMin("-85.05112878") @DecimalMax("85.05112878") double lat,
            @RequestParam @DecimalMin("-180") @DecimalMax("180") double lng,
            @RequestParam @DecimalMin("0.1") @DecimalMax("50") double radiusKm,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit) {
        return search.nearby(new GeoPoint(lat, lng), radiusKm, limit).stream().map(NearbyResponse::from).toList();
    }

    @GetMapping("/{driverId}")
    public DriverDetails driver(@PathVariable UUID driverId) {
        DriverProfile profile = search.profile(driverId);
        DriverProfile.Vehicle vehicle = profile.vehicle();
        return new DriverDetails(profile.id(), profile.displayName(), new VehicleDetails(
                vehicle.make(), vehicle.model(), vehicle.color(), vehicle.plate(), vehicle.summary()));
    }
}
