package io.github.alokjaiswal075.ridegrid.web.security;

import io.github.alokjaiswal075.ridegrid.security.TokenClaims;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * {@code ridegrid.security.*}: how a service checks callers.
 *
 * @param jwksUri         identity-service's JWK set, for checking token signatures
 * @param issuer          the {@code iss} every token must carry
 * @param internalToken   the shared secret that {@code /internal/**} callers send as {@code X-Internal-Token};
 *                        when blank, every internal call is refused
 * @param publicPaths     extra path patterns anyone may call, for example {@code /api/auth/**} in identity-service
 * @param queryTokenPaths path patterns that also accept {@code ?access_token=} on GET, for SSE clients that can't set
 *                        headers; empty by default because tokens in URLs end up in access logs
 */
@ConfigurationProperties("ridegrid.security")
public record RideGridSecurityProperties(
        @DefaultValue("http://localhost:8081/.well-known/jwks.json") String jwksUri,
        @DefaultValue(TokenClaims.DEFAULT_ISSUER) String issuer,
        String internalToken,
        @DefaultValue List<String> publicPaths,
        @DefaultValue List<String> queryTokenPaths) {

    public boolean hasInternalToken() {
        return internalToken != null && !internalToken.isBlank();
    }
}
