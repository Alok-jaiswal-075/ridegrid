package io.github.alokjaiswal075.ridegrid.trip.infra;

import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TripRepository extends JpaRepository<Trip, UUID> {
}
