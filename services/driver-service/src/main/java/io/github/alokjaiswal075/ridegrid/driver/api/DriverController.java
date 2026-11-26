package io.github.alokjaiswal075.ridegrid.driver.api;

import io.github.alokjaiswal075.ridegrid.driver.app.Availability;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverProfiles;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile.Vehicle;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A driver's own profile, availability and location. */
@RestController
@RequestMapping("/api/drivers/me")
@PreAuthorize("hasRole('DRIVER')")
public class DriverController {

    private final DriverProfiles profiles;
    private final Availability availability;
    private final LiveDriverStore live;

    public DriverController(DriverProfiles profiles, Availability availability, LiveDriverStore live) {
        this.profiles = profiles;
        this.availability = availability;
        this.live = live;
    }

    public record ProfileRequest(
            @NotBlank @Size(max = 40) String vehicleMake,
            @NotBlank @Size(max = 40) String vehicleModel,
            @NotBlank @Size(max = 40) String vehicleColor,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9 -]{2,20}", message = "letters, digits, spaces and dashes")
            String plateNumber) {
    }

    public record StateResponse(DriverStatus state) {
    }

    @GetMapping
    public DriverView me(Caller caller) {
        ProfileResponse profile = profiles.find(caller.userId()).map(ProfileResponse::from).orElse(null);
        return DriverView.of(profile, live.state(caller.userId()), live.lastSeen(caller.userId()).orElse(null));
    }

    @PutMapping("/profile")
    public ProfileResponse saveProfile(@Valid @RequestBody ProfileRequest request, Caller caller) {
        Vehicle vehicle = new Vehicle(request.vehicleMake(), request.vehicleModel(), request.vehicleColor(),
                request.plateNumber());
        String name = caller.name() == null || caller.name().isBlank() ? "Driver" : caller.name();
        return ProfileResponse.from(profiles.save(caller.userId(), name, vehicle));
    }

    @PostMapping("/online")
    public StateResponse goOnline(@Valid @RequestBody PositionRequest position, Caller caller) {
        return new StateResponse(availability.goOnline(caller.userId(), position.toGeoPoint()).status());
    }

    @PostMapping("/offline")
    public StateResponse goOffline(Caller caller) {
        return new StateResponse(availability.goOffline(caller.userId()).status());
    }

    /** 202: the position is recorded, nothing to return. */
    @PostMapping("/location")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void ping(@Valid @RequestBody PositionRequest position, Caller caller) {
        availability.ping(caller.userId(), position.toGeoPoint());
    }
}
