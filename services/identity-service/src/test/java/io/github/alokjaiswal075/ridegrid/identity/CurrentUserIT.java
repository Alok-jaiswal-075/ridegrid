package io.github.alokjaiswal075.ridegrid.identity;

import io.github.alokjaiswal075.ridegrid.identity.app.AdminSeeder;
import io.github.alokjaiswal075.ridegrid.identity.app.Login;
import io.github.alokjaiswal075.ridegrid.identity.app.Registration;
import io.github.alokjaiswal075.ridegrid.identity.domain.User;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class CurrentUserIT extends IdentityIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    Registration registration;

    @Autowired
    Login login;

    @Autowired
    AdminSeeder adminSeeder;

    @Autowired
    PasswordEncoder passwords;

    @BeforeEach
    void clean() {
        users.deleteAll();
    }

    @Test
    void aSignedInUserReadsTheirOwnAccount() throws Exception {
        UUID riderId = registration.register("lata@example.com", "password-1", "Lata", Role.RIDER);
        String token = login.login("lata@example.com", "password-1").value();

        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(riderId.toString()))
                .andExpect(jsonPath("$.email").value("lata@example.com"))
                .andExpect(jsonPath("$.displayName").value("Lata"))
                .andExpect(jsonPath("$.role").value("RIDER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void withoutATokenItIsUnauthorized() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void aTokenForADeletedAccountFindsNothing() throws Exception {
        UUID riderId = registration.register("gone@example.com", "password-1", "Gone", Role.RIDER);
        String token = login.login("gone@example.com", "password-1").value();
        users.deleteById(riderId);

        mvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
    }

    @Test
    void theAdminIsSeededOnceAndCanLogIn() {
        assertThat(adminSeeder.seed("Admin@RideGrid.local", "admin-password")).isTrue();
        assertThat(adminSeeder.seed("admin@ridegrid.local", "a-different-password")).isFalse();

        User admin = users.findByEmail("admin@ridegrid.local").orElseThrow();
        assertThat(admin.role()).isEqualTo(Role.ADMIN);
        assertThat(passwords.matches("admin-password", admin.passwordHash()))
                .as("a restart never resets the password").isTrue();
        assertThat(login.login("admin@ridegrid.local", "admin-password").value()).isNotBlank();
    }

    @Test
    void noConfiguredAdminMeansNoSeeding() {
        assertThat(adminSeeder.seed("", "")).isFalse();
        assertThat(adminSeeder.seed(null, null)).isFalse();
        assertThat(users.count()).isZero();
    }
}
