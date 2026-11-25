package io.github.alokjaiswal075.ridegrid.web.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Arrays;
import java.util.UUID;

/**
 * Rejects a correctly signed token whose claims RideGrid can't use: a subject that isn't a user id, or a missing or
 * unknown role. Such a token then fails with a 401 at the door instead of a 500 inside a controller.
 */
public class RideGridClaimsValidator implements OAuth2TokenValidator<Jwt> {

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        if (!isUuid(jwt.getSubject())) {
            return invalid("The token subject must be a user id");
        }
        String role = jwt.getClaimAsString(TokenClaims.ROLE);
        if (role == null || Arrays.stream(Role.values()).noneMatch(known -> known.name().equals(role))) {
            return invalid("The token has no known role");
        }
        return OAuth2TokenValidatorResult.success();
    }

    private static boolean isUuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static OAuth2TokenValidatorResult invalid(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null));
    }
}
