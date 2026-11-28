package io.github.alokjaiswal075.ridegrid.simulator;

import java.util.Locale;
import java.util.Map;

/**
 * Signs simulated users up and in through the public API. Each is named by role and number
 * ({@code sim-driver-007@sim.test}), so a second run reuses the first run's accounts: {@code EMAIL_TAKEN} on
 * sign-up is expected then.
 */
public class Accounts {

    static final String PASSWORD = "simulator-password";

    /** The two kinds of simulated user, named as the API names the roles. */
    public enum Role { DRIVER, RIDER }

    /**
     * A signed-in user.
     *
     * @param number from 1, unique within the role
     * @param token  the access token, valid for an hour, which is longer than any run
     */
    public record User(Role role, int number, String email, String name, String token) {
    }

    private final Gateway gateway;

    public Accounts(Gateway gateway) {
        this.gateway = gateway;
    }

    public User signIn(Role role, int number) throws InterruptedException {
        String label = role == Role.DRIVER ? "Driver" : "Rider";
        String email = "sim-%s-%03d@sim.test".formatted(role.name().toLowerCase(Locale.ROOT), number);
        String name = "Sim %s %d".formatted(label, number);

        Gateway.Reply signUp = gateway.post("/api/auth/register", null,
                Map.of("email", email, "password", PASSWORD, "displayName", name, "role", role.name()));
        if (!signUp.ok() && !signUp.code().equals("EMAIL_TAKEN")) {
            throw new SimulationException("Could not sign up " + email + ": " + signUp);
        }
        Gateway.Reply login = gateway.post("/api/auth/token", null, Map.of("email", email, "password", PASSWORD));
        if (!login.ok()) {
            throw new SimulationException("Could not log in " + email + ": " + login);
        }
        return new User(role, number, email, name, login.body().path("accessToken").asString());
    }
}
