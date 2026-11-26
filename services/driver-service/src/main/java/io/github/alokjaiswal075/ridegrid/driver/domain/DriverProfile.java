package io.github.alokjaiswal075.ridegrid.driver.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * What a driver drives. A driver needs a profile before going online, because riders are shown the vehicle and plate
 * when a driver is assigned.
 */
@Entity
@Table(name = "drivers")
public class DriverProfile {

    @Id
    private UUID id;

    @Column(name = "display_name", nullable = false, length = 80)
    private String displayName;

    @Column(name = "vehicle_make", nullable = false, length = 40)
    private String vehicleMake;

    @Column(name = "vehicle_model", nullable = false, length = 40)
    private String vehicleModel;

    @Column(name = "vehicle_color", nullable = false, length = 40)
    private String vehicleColor;

    @Column(name = "plate_number", nullable = false, length = 16)
    private String plateNumber;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    /** For JPA only. */
    protected DriverProfile() {
    }

    public static DriverProfile create(UUID driverId, String displayName, Vehicle vehicle, Instant now) {
        DriverProfile profile = new DriverProfile();
        profile.id = Objects.requireNonNull(driverId, "driverId");
        profile.createdAt = now;
        profile.update(displayName, vehicle, now);
        return profile;
    }

    public void update(String displayName, Vehicle vehicle, Instant now) {
        this.displayName = Objects.requireNonNull(displayName, "displayName").strip();
        this.vehicleMake = vehicle.make();
        this.vehicleModel = vehicle.model();
        this.vehicleColor = vehicle.color();
        this.plateNumber = vehicle.plate();
        this.updatedAt = now;
    }

    /** Plates are compared without case, spaces or dashes: "ka 01-ab 1234" and "KA01AB1234" are one plate. */
    public static String normalizePlate(String plate) {
        return Objects.requireNonNull(plate, "plate").replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    public UUID id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public Vehicle vehicle() {
        return new Vehicle(vehicleMake, vehicleModel, vehicleColor, plateNumber);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /**
     * A vehicle as stored: trimmed, with a normalized plate.
     */
    public record Vehicle(String make, String model, String color, String plate) {

        public Vehicle {
            make = Objects.requireNonNull(make, "make").strip();
            model = Objects.requireNonNull(model, "model").strip();
            color = Objects.requireNonNull(color, "color").strip();
            plate = normalizePlate(plate);
        }

        /** The line riders see, for example "White Maruti Dzire · KA01AB1234". */
        public String summary() {
            return color + " " + make + " " + model + " · " + plate;
        }
    }
}
