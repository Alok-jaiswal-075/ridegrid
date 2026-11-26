package io.github.alokjaiswal075.ridegrid.identity.api;

import io.github.alokjaiswal075.ridegrid.identity.app.CurrentUser;
import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final CurrentUser currentUser;

    public UserController(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    public record UserResponse(UUID userId, String email, String displayName, Role role) {

        static UserResponse from(User user) {
            return new UserResponse(user.id(), user.email(), user.displayName(), user.role());
        }
    }

    /** Any signed-in user, whatever the role, can read their own account. */
    @GetMapping("/me")
    public UserResponse me(Caller caller) {
        return UserResponse.from(currentUser.find(caller.userId()));
    }
}
