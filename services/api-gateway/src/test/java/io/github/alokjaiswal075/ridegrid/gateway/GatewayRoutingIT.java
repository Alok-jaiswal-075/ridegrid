package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Each public path reaches the service that owns it, with the path, query and body unchanged. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutingIT {

    static final Map<String, StubBackend> BACKENDS = Map.of(
            "identity", StubBackend.start("identity"),
            "driver", StubBackend.start("driver"),
            "trip", StubBackend.start("trip"),
            "dispatch", StubBackend.start("dispatch"),
            "notification", StubBackend.start("notification"));

    @DynamicPropertySource
    static void pointRoutesAtTheStubs(DynamicPropertyRegistry registry) {
        BACKENDS.forEach((name, backend) -> registry.add(name.toUpperCase() + "_URL", backend::url));
    }

    @AfterAll
    static void stopStubs() {
        BACKENDS.values().forEach(StubBackend::close);
    }

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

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
        HttpResponse<String> response = get(path + "?page=1");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode answer = JsonMapper.shared().readTree(response.body());
        assertThat(answer.get("service").asString()).isEqualTo(service);
        assertThat(answer.get("path").asString()).isEqualTo(path);
        assertThat(answer.get("query").asString()).isEqualTo("page=1");
    }

    @Test
    void aRequestBodyIsPassedThrough() throws Exception {
        String json = "{\"quoteId\":\"q-1\"}";
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/trips"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(BACKENDS.get("trip").lastRequest().method()).isEqualTo("POST");
        assertThat(BACKENDS.get("trip").lastRequest().body()).isEqualTo(json);
    }

    @Test
    void aPathNoServiceOwnsIsNotFound() throws Exception {
        assertThat(get("/api/payments/123").statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> get(String pathAndQuery) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(pathAndQuery)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String pathAndQuery) {
        return URI.create("http://localhost:" + port + pathAndQuery);
    }
}
