package io.github.alokjaiswal075.ridegrid.contracts;

import java.util.Objects;

/**
 * An amount in minor units (paise for INR), so money never goes through floating point.
 */
public record Money(long amount, String currency) {

    public static final String INR = "INR";

    public Money {
        Objects.requireNonNull(currency, "currency");
        if (amount < 0) {
            throw new IllegalArgumentException("amount must not be negative, was " + amount);
        }
        if (currency.length() != 3) {
            throw new IllegalArgumentException("currency must be an ISO-4217 code, was " + currency);
        }
    }

    public static Money inr(long paise) {
        return new Money(paise, INR);
    }
}
