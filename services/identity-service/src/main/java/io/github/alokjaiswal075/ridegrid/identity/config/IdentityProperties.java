package io.github.alokjaiswal075.ridegrid.identity.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code ridegrid.identity.*}.
 *
 * @param privateKeyLocation the PKCS#8 PEM file with the RSA signing key ({@code make keys} writes it). When the file
 *                           is missing, a throwaway key is generated, which is fine for tests and a single dev run
 *                           but invalidates every token on restart
 * @param tokenTtl           how long an access token is valid
 * @param adminEmail         the admin account created at startup if no account has this email; blank skips it
 * @param adminPassword      that account's initial password; never changed afterwards by the seeding
 */
@ConfigurationProperties("ridegrid.identity")
public record IdentityProperties(
        @DefaultValue("deploy/secrets/jwt-private.pem") String privateKeyLocation,
        @DefaultValue("1h") Duration tokenTtl,
        String adminEmail,
        String adminPassword) {
}
