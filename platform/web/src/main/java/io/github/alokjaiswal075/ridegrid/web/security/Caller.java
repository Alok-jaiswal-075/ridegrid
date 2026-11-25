package io.github.alokjaiswal075.ridegrid.web.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Objects;
import java.util.UUID;

/**
 * The authenticated user making the current request. Declare it as a controller method parameter and it is filled in
 * from the access token:
 *
 * <pre>{@code
 * @GetMapping("/api/trips/{id}")
 * TripResponse get(@PathVariable UUID id, Caller caller) { ... }
 * }</pre>
 *
 * @param name the display name from the token; may be null for tokens issued without one
 */
public record Caller(UUID userId, Role role, String name) {

    public Caller {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(role, "role");
    }

    /** Reads a token that {@link RideGridClaimsValidator} has already accepted. */
    public static Caller from(Jwt jwt) {
        return new Caller(
                UUID.fromString(jwt.getSubject()),
                Role.valueOf(jwt.getClaimAsString(TokenClaims.ROLE)),
                jwt.getClaimAsString(TokenClaims.NAME));
    }

    public boolean is(Role expected) {
        return role == expected;
    }
}
