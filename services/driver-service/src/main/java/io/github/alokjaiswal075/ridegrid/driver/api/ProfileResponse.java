package io.github.alokjaiswal075.ridegrid.driver.api;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;

import java.time.Instant;
import java.util.UUID;

public record ProfileResponse(UUID driverId, String displayName, VehicleView vehicle, Instant updatedAt) {

    public record VehicleView(String make, String model, String color, String plate) {
    }

    static ProfileResponse from(DriverProfile profile) {
        DriverProfile.Vehicle vehicle = profile.vehicle();
        return new ProfileResponse(profile.id(), profile.displayName(),
                new VehicleView(vehicle.make(), vehicle.model(), vehicle.color(), vehicle.plate()),
                profile.updatedAt());
    }
}
