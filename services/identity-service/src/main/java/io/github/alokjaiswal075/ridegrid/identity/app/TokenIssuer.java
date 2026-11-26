package io.github.alokjaiswal075.ridegrid.identity.app;

import com.nimbusds.jose.jwk.RSAKey;
import io.github.alokjaiswal075.ridegrid.identity.config.IdentityProperties;
import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridSecurityProperties;
import io.github.alokjaiswal075.ridegrid.web.security.TokenClaims;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Signs access tokens with the claims every RideGrid resource server checks. */
@Component
public class TokenIssuer {

    /** An access token and how many seconds it is valid. */
    public record IssuedToken(String value, long expiresInSeconds) {
    }

    private final JwtEncoder encoder;
    private final String keyId;
    private final String issuer;
    private final Duration ttl;
    private final Clock clock;

    public TokenIssuer(JwtEncoder encoder, RSAKey signingKey, RideGridSecurityProperties security,
                       IdentityProperties identity, Clock clock) {
        this.encoder = encoder;
        this.keyId = signingKey.getKeyID();
        this.issuer = security.issuer();
        this.ttl = identity.tokenTtl();
        this.clock = clock;
    }

    public IssuedToken issueFor(User user) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(user.id().toString())
                .claim(TokenClaims.ROLE, user.role().name())
                .claim(TokenClaims.NAME, user.displayName())
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .id(UUID.randomUUID().toString())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(keyId).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(token, ttl.toSeconds());
    }
}
