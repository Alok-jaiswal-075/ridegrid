package io.github.alokjaiswal075.ridegrid.dispatch.infra;

import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DispatchJobRepository extends JpaRepository<DispatchJob, UUID> {
}
