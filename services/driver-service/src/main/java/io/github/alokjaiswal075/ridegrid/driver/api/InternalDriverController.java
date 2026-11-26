package io.github.alokjaiswal075.ridegrid.driver.api;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverHolds;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverSearch;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.HoldResult;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.NearbyDriver;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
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
    private final DriverHolds holds;

    public InternalDriverController(DriverSearch search, DriverHolds holds) {
        this.search = search;
        this.holds = holds;
    }

    public record HoldRequest(
            @NotNull UUID offerId,
            @NotNull UUID tripId,
            @NotNull @Min(1) @Max(300) Integer ttlSeconds) {
    }

    /** @param reason null when held; otherwise NOT_AVAILABLE, OFFLINE or STALE */
    public record HoldResponse(boolean held, HoldResult reason) {
    }

    public record ConfirmRequest(@NotNull UUID tripId) {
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

    /**
     * 200 when held, 409 with the reason when not. Not being able to hold a driver is a normal answer (dispatch tries
     * the next candidate), so the body says why rather than being an error document.
     */
    @PostMapping("/{driverId}/holds")
    public ResponseEntity<HoldResponse> hold(@PathVariable UUID driverId, @Valid @RequestBody HoldRequest request) {
        HoldResult result = holds.hold(driverId, request.offerId(), request.tripId(),
                Duration.ofSeconds(request.ttlSeconds()));
        return result == HoldResult.HELD
                ? ResponseEntity.ok(new HoldResponse(true, null))
                : ResponseEntity.status(HttpStatus.CONFLICT).body(new HoldResponse(false, result));
    }

    /** Idempotent: 204 whether or not the driver was still held for this offer. */
    @DeleteMapping("/{driverId}/holds/{offerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@PathVariable UUID driverId, @PathVariable UUID offerId) {
        holds.release(driverId, offerId);
    }

    /** 200 when the driver is now on the trip; 409 {@code HOLD_LOST} otherwise. */
    @PostMapping("/{driverId}/holds/{offerId}/confirm")
    public void confirm(@PathVariable UUID driverId, @PathVariable UUID offerId,
                        @Valid @RequestBody ConfirmRequest request) {
        holds.confirm(driverId, offerId, request.tripId());
    }
}
