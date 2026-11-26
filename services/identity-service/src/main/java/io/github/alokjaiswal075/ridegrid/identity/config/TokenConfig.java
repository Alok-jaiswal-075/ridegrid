package io.github.alokjaiswal075.ridegrid.identity.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import io.github.alokjaiswal075.ridegrid.identity.infra.SigningKeys;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridJwt;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridSecurityProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.nio.file.Path;

/**
 * The signing key, and the encoder and decoder built on it. identity-service checks its own tokens (for
 * {@code /api/users/me}) with the public key it holds, instead of fetching its own JWKS over HTTP.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityProperties.class)
public class TokenConfig {

    @Bean
    public RSAKey signingKey(IdentityProperties properties) {
        return SigningKeys.loadOrGenerate(Path.of(properties.privateKeyLocation()));
    }

    @Bean
    public JwtEncoder jwtEncoder(RSAKey signingKey) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signingKey)));
    }

    /** Replaces ridegrid-web's JWKS-based decoder; same validation rules. */
    @Bean
    public JwtDecoder jwtDecoder(RSAKey signingKey, RideGridSecurityProperties security) throws JOSEException {
        return RideGridJwt.decoderFromPublicKey(signingKey.toRSAPublicKey(), security.issuer());
    }
}
