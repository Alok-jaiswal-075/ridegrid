package io.github.alokjaiswal075.ridegrid.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RideGridClaimsValidatorTest {

    private final RideGridClaimsValidator validator = new RideGridClaimsValidator();

    @Test
    void acceptsAUserIdSubjectWithAKnownRole() {
        assertThat(validator.validate(jwt(UUID.randomUUID().toString(), "DRIVER")).hasErrors()).isFalse();
    }

    @Test
    void refusesASubjectThatIsNotAUserId() {
        assertThat(validator.validate(jwt("alice", "RIDER")).getErrors())
                .singleElement()
                .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo("invalid_token"));
    }

    @Test
    void refusesAMissingOrUnknownRole() {
        assertThat(validator.validate(jwt(UUID.randomUUID().toString(), null)).hasErrors()).isTrue();
        assertThat(validator.validate(jwt(UUID.randomUUID().toString(), "SUPERUSER")).hasErrors()).isTrue();
        assertThat(validator.validate(jwt(UUID.randomUUID().toString(), "rider")).hasErrors())
                .as("role names are case-sensitive").isTrue();
    }

    @Test
    void rolesMapToSpringAuthorities() {
        assertThat(Role.ADMIN.authority()).isEqualTo("ROLE_ADMIN");
    }

    private static Jwt jwt(String subject, String role) {
        Jwt.Builder builder = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60));
        if (role != null) {
            builder.claim(TokenClaims.ROLE, role);
        }
        return builder.build();
    }
}
