package io.github.alokjaiswal075.ridegrid.web.security;

/**
 * Claim names and the issuer of RideGrid access tokens, shared by identity-service (which signs them) and every
 * resource server (which checks them).
 */
public final class TokenClaims {

    public static final String DEFAULT_ISSUER = "ridegrid-identity";

    /** One of {@link Role}. */
    public static final String ROLE = "role";

    /** The user's display name, so services can show it without calling identity-service. */
    public static final String NAME = "name";

    private TokenClaims() {
    }
}
