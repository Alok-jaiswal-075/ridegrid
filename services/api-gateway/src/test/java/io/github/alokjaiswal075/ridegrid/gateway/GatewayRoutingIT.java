package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.netty.http.client.HttpClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Each public path reaches the service that owns it, with the path, query and body unchanged. */
class GatewayRoutingIT extends GatewayIntegrationTest {

    /** The client the gateway forwards requests with */
    @Autowired
    HttpClient upstreamClient;

    @ParameterizedTest(name = "{0} goes to {1}")
    @CsvSource({
            "/api/auth/token, identity",
            "/api/users/me, identity",
            "/.well-known/jwks.json, identity",
            "/api/drivers/me/location, driver",
            "/api/admin/drivers, driver",
            "/api/trips/quotes, trip",
            "/api/admin/trips, trip",
            "/api/dispatch/offers/current, dispatch",
            "/api/notifications/stream, notification"})
    void eachPathReachesTheServiceThatOwnsIt(String path, String service) throws Exception {
        HttpResponse<String> response = get(path + "?page=1", riderToken());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode answer = JsonMapper.shared().readTree(response.body());
        assertThat(answer.get("service").asString()).isEqualTo(service);
        assertThat(answer.get("path").asString()).isEqualTo(path);
        assertThat(answer.get("query").asString()).isEqualTo("page=1");
    }

    @Test
    void aRequestBodyIsPassedThrough() throws Exception {
        String json = "{\"quoteId\":\"q-1\"}";
        HttpResponse<String> response = send(request("/api/trips")
                .header("Authorization", "Bearer " + riderToken())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(backend("trip").lastRequest().method()).isEqualTo("POST");
        assertThat(backend("trip").lastRequest().body()).isEqualTo(json);
    }

    @Test
    void aPathNoServiceOwnsIsANotFoundProblem() throws Exception {
        HttpResponse<String> response = get("/api/payments/123", riderToken());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonMapper.shared().readTree(response.body()).get("code").asString()).isEqualTo("NOT_FOUND");
    }

    @Test
    void aServiceThatIsDownIsUnavailableNotAnError() throws Exception {
        HttpResponse<String> response = get("/api/unreachable/thing", riderToken());

        assertThat(response.statusCode()).isEqualTo(503);
        JsonNode problem = JsonMapper.shared().readTree(response.body());
        assertThat(problem.get("code").asString()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(problem.get("requestId").asString())
                .isEqualTo(response.headers().firstValue("X-Request-Id").orElseThrow());
    }

    /** Without the cap, a recreated service container would get 503s for as long as Docker's DNS TTL (600 s). */
    @Test
    void serviceAddressesAreLookedUpAgainWithinTenSeconds() {
        assertThat(upstreamClient.configuration().getNameResolverProvider().cacheMaxTimeToLive())
                .isEqualTo(Duration.ofSeconds(10));
    }
}
