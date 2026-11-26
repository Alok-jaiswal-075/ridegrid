package io.github.alokjaiswal075.ridegrid.identity;

import io.github.alokjaiswal075.ridegrid.identity.app.Registration;
import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class RegistrationIT extends IdentityIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwords;

    @Autowired
    Registration registration;

    @BeforeEach
    void clean() {
        users.deleteAll();
    }

    @Test
    void aRiderSignsUpAndOnlyAPasswordHashIsStored() throws Exception {
        String body = register("Meera@Example.com", "correct horse", "Meera", "RIDER")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        User user = users.findByEmail("meera@example.com").orElseThrow();
        assertThat(body).contains(user.id().toString());
        assertThat(user.role()).isEqualTo(Role.RIDER);
        assertThat(user.passwordHash()).startsWith("$2a$10$").doesNotContain("correct horse");
        assertThat(passwords.matches("correct horse", user.passwordHash())).isTrue();
    }

    @Test
    void aDriverCanSignUpToo() throws Exception {
        register("arjun@example.com", "long enough", "Arjun", "DRIVER").andExpect(status().isCreated());

        assertThat(users.findByEmail("arjun@example.com").orElseThrow().role()).isEqualTo(Role.DRIVER);
    }

    @Test
    void theSameEmailInAnyCaseIsTaken() throws Exception {
        register("dev@example.com", "password-1", "Dev", "RIDER").andExpect(status().isCreated());

        register("DEV@example.com", "password-2", "Dev Again", "DRIVER")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
    }

    @Test
    void nobodyCanSignUpAsAnAdmin() throws Exception {
        register("boss@example.com", "password-1", "Boss", "ADMIN")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROLE_NOT_ALLOWED"));
        assertThat(users.count()).isZero();
    }

    @Test
    void invalidFieldsAreListed() throws Exception {
        register("not-an-email", "short", "", "RIDER")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("password")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("displayName")));
    }

    @Test
    void aPasswordLongerThanBcryptCanReadIsRefused() throws Exception {
        // 30 characters, but 90 bytes in UTF-8
        register("long@example.com", "€".repeat(30), "Long", "RIDER")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_TOO_LONG"));
    }

    @Test
    void twoSignUpsRacingForOneEmailCreateOneAccount() throws Exception {
        int contenders = 8;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UUID>> attempts = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < contenders; i++) {
                attempts.add(threads.submit(() -> {
                    start.await();
                    return registration.register("race@example.com", "password-1", "Racer", Role.RIDER);
                }));
            }
            start.countDown();
        }

        int created = 0;
        int taken = 0;
        for (Future<UUID> attempt : attempts) {
            try {
                attempt.get();
                created++;
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(ApiException.class);
                assertThat(((ApiException) e.getCause()).code()).isEqualTo("EMAIL_TAKEN");
                taken++;
            }
        }
        assertThat(created).isEqualTo(1);
        assertThat(taken).isEqualTo(contenders - 1);
        assertThat(users.count()).isEqualTo(1);
    }

    private ResultActions register(String email, String password, String displayName, String role)
            throws Exception {
        return mvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s", "displayName": "%s", "role": "%s"}
                        """.formatted(email, password, displayName, role)));
    }
}
