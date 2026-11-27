package io.github.alokjaiswal075.ridegrid.dispatch.api;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.dispatch.app.OfferResponses;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.Offer;
import io.github.alokjaiswal075.ridegrid.dispatch.domain.OfferStatus;
import io.github.alokjaiswal075.ridegrid.dispatch.infra.DispatchJobRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/** A driver's offers: see the open one, accept it or decline it. */
@RestController
@RequestMapping("/api/dispatch/offers")
@PreAuthorize("hasRole('DRIVER')")
public class OfferController {

    private final OfferResponses responses;
    private final DispatchJobRepository jobs;

    public OfferController(OfferResponses responses, DispatchJobRepository jobs) {
        this.responses = responses;
        this.jobs = jobs;
    }

    public record OfferView(UUID offerId, UUID tripId, OfferStatus status, GeoPoint pickup, GeoPoint dropoff,
                            Money fare, int distanceMeters, Instant expiresAt) {
    }

    @GetMapping("/current")
    public OfferView current(Caller caller) {
        Offer offer = responses.current(caller.userId())
                .orElseThrow(() -> ApiException.notFound(OfferResponses.OFFER_NOT_FOUND, "No open offer"));
        return view(offer);
    }

    @PostMapping("/{offerId}/accept")
    public OfferView accept(@PathVariable UUID offerId, Caller caller) {
        return view(responses.accept(caller.userId(), offerId));
    }

    @PostMapping("/{offerId}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@PathVariable UUID offerId, Caller caller) {
        responses.decline(caller.userId(), offerId);
    }

    private OfferView view(Offer offer) {
        DispatchJob job = jobs.findById(offer.tripId()).orElseThrow();
        return new OfferView(offer.id(), offer.tripId(), offer.status(), job.pickup(), job.dropoff(), job.fare(),
                offer.distanceMeters(), offer.expiresAt());
    }
}
