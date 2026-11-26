package io.github.alokjaiswal075.ridegrid.gateway.config;

import io.github.alokjaiswal075.ridegrid.security.TokenClaims;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ridegrid.security.*}, the same keys the services use.
 *
 * @param jwksUri identity-service's public keys
 * @param issuer  the {@code iss} every token must carry
 */
@ConfigurationProperties("ridegrid.security")
public record GatewaySecurityProperties(
        @DefaultValue("http://localhost:8081/.well-known/jwks.json") String jwksUri,
        @DefaultValue(TokenClaims.DEFAULT_ISSUER) String issuer) {
}
