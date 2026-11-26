package io.github.alokjaiswal075.ridegrid.identity;

import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The users table as Flyway creates it, used through the JPA mapping. */
class UserRepositoryIT extends IdentityIntegrationTest {

    @Autowired
    UserRepository users;

    @BeforeEach
    void clean() {
        users.deleteAll();
    }

    @Test
    void savesAndFindsAUserByNormalizedEmail() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        User saved = users.save(User.create("  Asha@Example.COM ", "$2a$10$hash", " Asha ", Role.RIDER, now));

        User found = users.findByEmail(User.normalizeEmail("ASHA@example.com")).orElseThrow();

        assertThat(found.id()).isEqualTo(saved.id());
        assertThat(found.email()).isEqualTo("asha@example.com");
        assertThat(found.displayName()).isEqualTo("Asha");
        assertThat(found.role()).isEqualTo(Role.RIDER);
        assertThat(found.createdAt()).isEqualTo(now);
    }

    @Test
    void theDatabaseRefusesASecondAccountWithTheSameEmail() {
        users.saveAndFlush(User.create("ravi@example.com", "$2a$10$hash", "Ravi", Role.DRIVER, Instant.now()));

        assertThatThrownBy(() -> users.saveAndFlush(
                User.create("RAVI@example.com", "$2a$10$other", "Ravi Two", Role.RIDER, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_email_key");
    }
}
