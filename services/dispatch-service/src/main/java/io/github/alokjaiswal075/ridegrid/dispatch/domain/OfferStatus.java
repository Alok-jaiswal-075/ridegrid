package io.github.alokjaiswal075.ridegrid.dispatch.domain;

/** An offer is PENDING for at most its time limit, then ends exactly one way. */
public enum OfferStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    EXPIRED,
    CANCELLED
}
