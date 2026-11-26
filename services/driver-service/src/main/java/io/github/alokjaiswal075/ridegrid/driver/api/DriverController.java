package io.github.alokjaiswal075.ridegrid.driver.api;

import io.github.alokjaiswal075.ridegrid.driver.app.DriverProfiles;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile.Vehicle;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A driver's own profile and, from the next steps, their availability and location. */
@RestController
@RequestMapping("/api/drivers/me")
@PreAuthorize("hasRole('DRIVER')")
public class DriverController {

    private final DriverProfiles profiles;

    public DriverController(DriverProfiles profiles) {
        this.profiles = profiles;
    }

    public record ProfileRequest(
            @NotBlank @Size(max = 40) String vehicleMake,
            @NotBlank @Size(max = 40) String vehicleModel,
            @NotBlank @Size(max = 40) String vehicleColor,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9 -]{2,20}", message = "letters, digits, spaces and dashes")
            String plateNumber) {
    }

    @PutMapping("/profile")
    public ProfileResponse saveProfile(@Valid @RequestBody ProfileRequest request, Caller caller) {
        Vehicle vehicle = new Vehicle(request.vehicleMake(), request.vehicleModel(), request.vehicleColor(),
                request.plateNumber());
        String name = caller.name() == null || caller.name().isBlank() ? "Driver" : caller.name();
        return ProfileResponse.from(profiles.save(caller.userId(), name, vehicle));
    }
}
