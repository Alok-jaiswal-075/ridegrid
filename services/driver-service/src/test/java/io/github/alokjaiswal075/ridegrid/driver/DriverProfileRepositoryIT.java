package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile.Vehicle;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DriverProfileRepositoryIT extends DriverIntegrationTest {

    @Autowired
    DriverProfileRepository profiles;

    @BeforeEach
    void clean() {
        profiles.deleteAll();
    }

    @Test
    void savesAProfileWithANormalizedPlate() {
        UUID driverId = UUID.randomUUID();
        profiles.save(DriverProfile.create(driverId, " Ravi ",
                new Vehicle("Maruti", "Dzire", "White", "ka 01-ab 1234"), Instant.now()));

        DriverProfile found = profiles.findById(driverId).orElseThrow();

        assertThat(found.displayName()).isEqualTo("Ravi");
        assertThat(found.vehicle().plate()).isEqualTo("KA01AB1234");
        assertThat(found.vehicle().summary()).isEqualTo("White Maruti Dzire · KA01AB1234");
    }

    @Test
    void twoDriversCannotRegisterOnePlate() {
        profiles.saveAndFlush(DriverProfile.create(UUID.randomUUID(), "Ravi",
                new Vehicle("Maruti", "Dzire", "White", "KA01AB1234"), Instant.now()));

        assertThatThrownBy(() -> profiles.saveAndFlush(DriverProfile.create(UUID.randomUUID(), "Imran",
                new Vehicle("Hyundai", "Aura", "Grey", "ka-01-ab-1234"), Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("drivers_plate_number_key");
    }
}
