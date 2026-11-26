package io.github.alokjaiswal075.ridegrid.driver.app;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile.Vehicle;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/** Creates and updates a driver's vehicle profile. */
@Service
public class DriverProfiles {

    public static final String PLATE_TAKEN = "PLATE_TAKEN";
    public static final String INVALID_PLATE = "INVALID_PLATE";
    static final int MAX_PLATE_LENGTH = 16;

    private static final String PLATE_UNIQUE_CONSTRAINT = "drivers_plate_number_key";

    private final DriverProfileRepository profiles;
    private final Clock clock;

    public DriverProfiles(DriverProfileRepository profiles, Clock clock) {
        this.profiles = profiles;
        this.clock = clock;
    }

    /**
     * Creates the profile, or replaces the vehicle of an existing one.
     *
     * @param displayName from the access token, so riders see the name the driver signed up with
     * @throws ApiException 409 {@code PLATE_TAKEN} if another driver has this plate
     */
    @Transactional
    public DriverProfile save(UUID driverId, String displayName, Vehicle vehicle) {
        if (vehicle.plate().length() < 2 || vehicle.plate().length() > MAX_PLATE_LENGTH) {
            throw ApiException.badRequest(INVALID_PLATE, "A plate has 2 to 16 letters and digits");
        }
        DriverProfile profile = profiles.findById(driverId)
                .map(existing -> {
                    existing.update(displayName, vehicle, clock.instant());
                    return existing;
                })
                .orElseGet(() -> DriverProfile.create(driverId, displayName, vehicle, clock.instant()));
        try {
            return profiles.saveAndFlush(profile);
        } catch (DataIntegrityViolationException e) {
            if (violates(e, PLATE_UNIQUE_CONSTRAINT)) {
                throw ApiException.conflict(PLATE_TAKEN, "Another driver has registered this plate");
            }
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public Optional<DriverProfile> find(UUID driverId) {
        return profiles.findById(driverId);
    }

    private static boolean violates(DataIntegrityViolationException e, String constraint) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return constraint.equals(violation.getConstraintName());
            }
        }
        return false;
    }
}
