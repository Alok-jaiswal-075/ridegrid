package io.github.alokjaiswal075.ridegrid.identity.api;

import io.github.alokjaiswal075.ridegrid.identity.app.Registration;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Public endpoints: anyone may sign up (and, from the next step, log in). */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final Registration registration;

    public AuthController(Registration registration) {
        this.registration = registration;
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 80) String displayName,
            @NotNull Role role) {
    }

    public record RegisterResponse(UUID userId) {
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request) {
        UUID userId = registration.register(request.email(), request.password(), request.displayName(),
                request.role());
        return new RegisterResponse(userId);
    }
}
