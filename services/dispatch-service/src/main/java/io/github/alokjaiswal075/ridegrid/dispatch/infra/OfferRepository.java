package io.github.alokjaiswal075.ridegrid.dispatch.infra;

import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OfferRepository extends JpaRepository<Offer, UUID> {
}
