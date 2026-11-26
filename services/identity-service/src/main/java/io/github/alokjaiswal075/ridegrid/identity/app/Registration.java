package io.github.alokjaiswal075.ridegrid.identity.app;

import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;

/** Creates rider and driver accounts. Admins are never created here, only seeded at startup. */
@Service
public class Registration {

    public static final String EMAIL_TAKEN = "EMAIL_TAKEN";
    public static final String ROLE_NOT_ALLOWED = "ROLE_NOT_ALLOWED";
    public static final String PASSWORD_TOO_LONG = "PASSWORD_TOO_LONG";

    /** BCrypt only reads the first 72 bytes, and Spring Security refuses longer input instead of truncating it. */
    static final int MAX_PASSWORD_BYTES = 72;

    private static final String EMAIL_UNIQUE_CONSTRAINT = "users_email_key";

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final Clock clock;

    public Registration(UserRepository users, PasswordEncoder passwords, Clock clock) {
        this.users = users;
        this.passwords = passwords;
        this.clock = clock;
    }

    /**
     * @return the new user's id
     * @throws ApiException 409 {@code EMAIL_TAKEN} if the email is registered already, also when two sign-ups race
     */
    @Transactional
    public UUID register(String email, String password, String displayName, Role role) {
        if (role != Role.RIDER && role != Role.DRIVER) {
            throw ApiException.badRequest(ROLE_NOT_ALLOWED, "Only RIDER and DRIVER accounts can sign up");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw ApiException.badRequest(PASSWORD_TOO_LONG, "The password must fit in 72 bytes");
        }
        String normalized = User.normalizeEmail(email);
        if (users.existsByEmail(normalized)) {
            throw emailTaken();
        }
        User user = User.create(normalized, passwords.encode(password), displayName, role, clock.instant());
        try {
            // Flush now, so a sign-up that raced past the check above fails here, inside this method
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (violates(e, EMAIL_UNIQUE_CONSTRAINT)) {
                throw emailTaken();
            }
            throw e;
        }
        return user.id();
    }

    private static ApiException emailTaken() {
        return ApiException.conflict(EMAIL_TAKEN, "An account with this email already exists");
    }

    private static boolean violates(DataIntegrityViolationException e, String constraint) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return constraint.equals(violation.getConstraintName());
            }
        }
        return false;
    }
}
