package io.github.alokjaiswal075.ridegrid.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The default security of a RideGrid service, end to end through the real filter chains with RS256 tokens.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityDefaultsTest {

    private static final UUID USER_ID = UUID.fromString("5a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");

    @Autowired
    MockMvc mvc;

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        expectProblem(mvc.perform(get("/secure/me")), 401, "UNAUTHORIZED")
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void validTokenReachesTheControllerAsACaller() throws Exception {
        mvc.perform(get("/secure/me").header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.valid(USER_ID, "RIDER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER_ID.toString()))
                .andExpect(jsonPath("$.role").value("RIDER"))
                .andExpect(jsonPath("$.name").value("Test User"));
    }

    @Test
    void expiredTokenIsInvalid() throws Exception {
        String expired = TestTokens.sign(TestTokens.KEYS, USER_ID.toString(), "RIDER", TestTokens.ISSUER,
                Instant.now().minusSeconds(300));

        expectProblem(mvc.perform(get("/secure/me").header(HttpHeaders.AUTHORIZATION, bearer(expired))),
                401, "INVALID_TOKEN");
    }

    @Test
    void tokenFromAnotherIssuerIsInvalid() throws Exception {
        String foreign = TestTokens.sign(TestTokens.KEYS, USER_ID.toString(), "RIDER", "someone-else",
                Instant.now().plusSeconds(600));

        expectProblem(mvc.perform(get("/secure/me").header(HttpHeaders.AUTHORIZATION, bearer(foreign))),
                401, "INVALID_TOKEN");
    }

    @Test
    void tokenSignedWithAnotherKeyIsInvalid() throws Exception {
        String forged = TestTokens.sign(TestTokens.OTHER_KEYS, USER_ID.toString(), "ADMIN", TestTokens.ISSUER,
                Instant.now().plusSeconds(600));

        expectProblem(mvc.perform(get("/secure/me").header(HttpHeaders.AUTHORIZATION, bearer(forged))),
                401, "INVALID_TOKEN");
    }

    @Test
    void tokenWithoutAKnownRoleIsInvalid() throws Exception {
        String noRole = TestTokens.sign(TestTokens.KEYS, USER_ID.toString(), null, TestTokens.ISSUER,
                Instant.now().plusSeconds(600));
        String unknownRole = TestTokens.sign(TestTokens.KEYS, USER_ID.toString(), "SUPERUSER", TestTokens.ISSUER,
                Instant.now().plusSeconds(600));

        expectProblem(mvc.perform(get("/secure/me").header(HttpHeaders.AUTHORIZATION, bearer(noRole))),
                401, "INVALID_TOKEN");
        expectProblem(mvc.perform(get("/secure/me").header(HttpHeaders.AUTHORIZATION, bearer(unknownRole))),
                401, "INVALID_TOKEN");
    }

    @Test
    void tokenWhoseSubjectIsNotAUserIdIsInvalid() throws Exception {
        String badSubject = TestTokens.sign(TestTokens.KEYS, "alice", "RIDER", TestTokens.ISSUER,
                Instant.now().plusSeconds(600));

        expectProblem(mvc.perform(get("/secure/me").header(HttpHeaders.AUTHORIZATION, bearer(badSubject))),
                401, "INVALID_TOKEN");
    }

    @Test
    void wrongRoleIsForbidden() throws Exception {
        expectProblem(mvc.perform(get("/secure/admin")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.valid(USER_ID, "RIDER")))),
                403, "FORBIDDEN");
    }

    @Test
    void rightRolePassesTheMethodRule() throws Exception {
        mvc.perform(get("/secure/admin").header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.valid(USER_ID, "ADMIN"))))
                .andExpect(status().isOk());
    }

    @Test
    void configuredPublicPathNeedsNoToken() throws Exception {
        mvc.perform(get("/public/ping")).andExpect(status().isOk());
    }

    @Test
    void internalPathRefusesCallsWithoutTheInternalToken() throws Exception {
        expectProblem(mvc.perform(get("/internal/ping")), 401, "UNAUTHORIZED");
        expectProblem(mvc.perform(get("/internal/ping").header("X-Internal-Token", "guess")), 401, "UNAUTHORIZED");
    }

    @Test
    void internalPathIgnoresUserTokens() throws Exception {
        expectProblem(mvc.perform(get("/internal/ping")
                        .header(HttpHeaders.AUTHORIZATION, bearer(TestTokens.valid(USER_ID, "ADMIN")))),
                401, "UNAUTHORIZED");
    }

    @Test
    void internalPathAcceptsTheInternalToken() throws Exception {
        mvc.perform(get("/internal/ping").header("X-Internal-Token", "test-internal-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.caller").value("internal-service"));
    }

    @Test
    void queryTokenWorksOnlyOnConfiguredPaths() throws Exception {
        String token = TestTokens.valid(USER_ID, "DRIVER");

        mvc.perform(get("/stream").param("access_token", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER_ID.toString()));
        expectProblem(mvc.perform(get("/secure/me").param("access_token", token)), 401, "UNAUTHORIZED");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static ResultActions expectProblem(ResultActions result, int status, String code) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code));
    }
}
