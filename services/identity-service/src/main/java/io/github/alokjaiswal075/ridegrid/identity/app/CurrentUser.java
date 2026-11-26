package io.github.alokjaiswal075.ridegrid.identity.app;

import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class CurrentUser {

    public static final String USER_NOT_FOUND = "USER_NOT_FOUND";

    private final UserRepository users;

    public CurrentUser(UserRepository users) {
        this.users = users;
    }

    /** @throws ApiException 404 if the token is valid but the account no longer exists */
    @Transactional(readOnly = true)
    public User find(UUID userId) {
        return users.findById(userId)
                .orElseThrow(() -> ApiException.notFound(USER_NOT_FOUND, "This account no longer exists"));
    }
}
