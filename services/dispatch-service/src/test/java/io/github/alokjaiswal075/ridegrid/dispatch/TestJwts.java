package io.github.alokjaiswal075.ridegrid.dispatch;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/**
 * Signed-in callers for MockMvc. The token's signature checks are covered in platform/web; here only its claims
 * matter.
 */
final class TestJwts {

    private TestJwts() {
    }

    static JwtRequestPostProcessor as(UUID userId, String role, String name) {
        return jwt()
                .jwt(token -> token.subject(userId.toString()).claim("role", role).claim("name", name))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    static JwtRequestPostProcessor rider(UUID riderId) {
        return as(riderId, "RIDER", "Asha");
    }

    static JwtRequestPostProcessor driver(UUID driverId) {
        return as(driverId, "DRIVER", "Ravi");
    }
}
