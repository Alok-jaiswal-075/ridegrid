package io.github.alokjaiswal075.ridegrid.identity.app;

import io.github.alokjaiswal075.ridegrid.identity.config.IdentityProperties;
import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Creates the admin account on startup, because sign-up never grants ADMIN.
 *
 * <p>It only ever creates: if the email already has an account, nothing changes, so an admin who changed the
 * password keeps it across restarts. Two instances starting together are fine: the unique email makes the second
 * insert fail, and that failure is ignored.
 */
@Component
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final IdentityProperties properties;
    private final Clock clock;

    public AdminSeeder(UserRepository users, PasswordEncoder passwords, IdentityProperties properties, Clock clock) {
        this.users = users;
        this.passwords = passwords;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed(properties.adminEmail(), properties.adminPassword());
    }

    /** @return true if a new admin account was created */
    public boolean seed(String email, String password) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            log.info("No admin account configured (RIDEGRID_ADMIN_EMAIL and RIDEGRID_ADMIN_PASSWORD)");
            return false;
        }
        String normalized = User.normalizeEmail(email);
        if (users.existsByEmail(normalized)) {
            return false;
        }
        try {
            users.saveAndFlush(User.create(normalized, passwords.encode(password), "Admin", Role.ADMIN,
                    clock.instant()));
        } catch (DataIntegrityViolationException e) {
            return false;
        }
        log.info("Created the admin account {}", normalized);
        return true;
    }
}
