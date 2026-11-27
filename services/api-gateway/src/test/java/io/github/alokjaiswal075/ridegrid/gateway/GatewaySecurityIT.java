package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** The gateway turns away bad tokens and internal paths before any service sees the request. */
class GatewaySecurityIT extends GatewayIntegrationTest {

    @Test
    void withoutATokenTheRequestStopsAtTheGateway() throws Exception {
        HttpResponse<String> response = get("/api/trips/123");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(v -> v.startsWith("Bearer"));
        assertThat(problem(response).get("code").asString()).isEqualTo("UNAUTHORIZED");
        assertThat(backend("trip").lastRequest()).as("the service never saw it").isNull();
    }

    @Test
    void aValidTokenIsForwardedUnchanged() throws Exception {
        String token = riderToken();

        HttpResponse<String> response = get("/api/trips/123", token);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(backend("trip").lastRequest().headers().get("authorization")).isEqualTo("Bearer " + token);
    }

    @Test
    void expiredForgedAndForeignTokensAreInvalid() throws Exception {
        String expired = TestTokens.sign(TestTokens.KEY, RIDER_ID.toString(), "RIDER", TestTokens.ISSUER,
                Instant.now().minusSeconds(300));
        String forged = TestTokens.sign(TestTokens.OTHER_KEY, RIDER_ID.toString(), "ADMIN", TestTokens.ISSUER,
                Instant.now().plusSeconds(600));
        String foreign = TestTokens.sign(TestTokens.KEY, RIDER_ID.toString(), "RIDER", "someone-else",
                Instant.now().plusSeconds(600));
        String unknownRole = TestTokens.sign(TestTokens.KEY, RIDER_ID.toString(), "SUPERUSER", TestTokens.ISSUER,
                Instant.now().plusSeconds(600));

        for (String token : new String[] {expired, forged, foreign, unknownRole}) {
            HttpResponse<String> response = get("/api/trips/123", token);
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(problem(response).get("code").asString()).isEqualTo("INVALID_TOKEN");
        }
        assertThat(backend("trip").lastRequest()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/token", "/api/auth/register", "/.well-known/jwks.json"})
    void signUpLoginAndTheKeysNeedNoToken(String path) throws Exception {
        assertThat(get(path).statusCode()).isEqualTo(200);
    }

    @Test
    void theActuatorIsOnlyOnTheUnpublishedManagementPort() throws Exception {
        HttpResponse<String> metrics = http.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> health = http.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + managementPort + "/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains("application=\"api-gateway\"");
        assertThat(get("/actuator/prometheus").statusCode()).as("not on the public port").isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/internal/drivers/nearby", "/internal", "/INTERNAL/drivers/1", "//internal//drivers"})
    void internalPathsDoNotExistFromOutside(String path) throws Exception {
        HttpResponse<String> response = get(path, TestTokens.valid(RIDER_ID, "ADMIN"));

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(problem(response).get("code").asString()).isEqualTo("NOT_FOUND");
    }

    @Test
    void onlyTheEventStreamAcceptsATokenInTheQuery() throws Exception {
        String token = riderToken();

        assertThat(get("/api/notifications/stream?access_token=" + token).statusCode()).isEqualTo(200);
        HttpResponse<String> elsewhere = get("/api/trips/123?access_token=" + token);
        assertThat(elsewhere.statusCode()).isEqualTo(401);
        assertThat(problem(elsewhere).get("code").asString()).isEqualTo("UNAUTHORIZED");
    }

    private static JsonNode problem(HttpResponse<String> response) {
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        return JsonMapper.shared().readTree(response.body());
    }
}
