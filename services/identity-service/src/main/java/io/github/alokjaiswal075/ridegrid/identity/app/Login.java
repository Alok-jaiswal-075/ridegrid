package io.github.alokjaiswal075.ridegrid.identity.app;

import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Exchanges an email and password for an access token. */
@Service
public class Login {

    public static final String BAD_CREDENTIALS = "BAD_CREDENTIALS";

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final TokenIssuer tokens;
    /** Checked against when the email is unknown, so both failures take the same BCrypt time. */
    private final String unknownUserHash;

    public Login(UserRepository users, PasswordEncoder passwords, TokenIssuer tokens) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.unknownUserHash = passwords.encode("no account has this password");
    }

    /**
     * @throws ApiException 401 {@code BAD_CREDENTIALS} for an unknown email and for a wrong password alike, so the
     *                      answer doesn't reveal which emails have accounts
     */
    @Transactional(readOnly = true)
    public TokenIssuer.IssuedToken login(String email, String password) {
        Optional<User> user = users.findByEmail(User.normalizeEmail(email));
        String hash = user.map(User::passwordHash).orElse(unknownUserHash);
        boolean matches = passwords.matches(password, hash);
        if (user.isEmpty() || !matches) {
            throw ApiException.unauthorized(BAD_CREDENTIALS, "The email or password is wrong");
        }
        return tokens.issueFor(user.get());
    }
}
