package io.github.alokjaiswal075.ridegrid.driver.infra;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DriverProfileRepository extends JpaRepository<DriverProfile, UUID> {
}
