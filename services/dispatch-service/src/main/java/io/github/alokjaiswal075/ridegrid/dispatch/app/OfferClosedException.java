package io.github.alokjaiswal075.ridegrid.dispatch.app;

import java.util.UUID;

/** The offer can no longer be answered: it expired, was cancelled, or already has an answer. */
public class OfferClosedException extends RuntimeException {

    public OfferClosedException(UUID offerId) {
        super("Offer " + offerId + " is closed");
    }
}
