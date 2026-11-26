package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** One id per request, the same at the client, in the service, and in error bodies. */
class RequestIdIT extends GatewayIntegrationTest {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Test
    void aRequestWithoutAnIdGetsOneThatTheServiceSeesToo() throws Exception {
        HttpResponse<String> response = get("/api/trips/123", riderToken());

        String requestId = response.headers().firstValue("X-Request-Id").orElseThrow();
        assertThat(requestId).matches(UUID_PATTERN);
        assertThat(backend("trip").lastRequest().headers().get("x-request-id")).isEqualTo(requestId);
        assertThat(response.headers().allValues("X-Request-Id")).as("one value, not one per hop").hasSize(1);
    }

    @Test
    void aWellFormedIdFromTheClientIsKept() throws Exception {
        HttpResponse<String> response = send(request("/api/trips/123")
                .header("Authorization", "Bearer " + riderToken())
                .header("X-Request-Id", "client-req-42")
                .GET());

        assertThat(response.headers().firstValue("X-Request-Id")).hasValue("client-req-42");
        assertThat(backend("trip").lastRequest().headers().get("x-request-id")).isEqualTo("client-req-42");
    }

    @Test
    void aMalformedIdIsReplaced() throws Exception {
        HttpResponse<String> response = send(request("/api/trips/123")
                .header("Authorization", "Bearer " + riderToken())
                .header("X-Request-Id", "x".repeat(65))
                .GET());

        assertThat(response.headers().firstValue("X-Request-Id")).hasValueSatisfying(id -> assertThat(id)
                .matches(UUID_PATTERN));
    }

    @Test
    void refusalsByTheGatewayCarryTheIdInTheirBody() throws Exception {
        HttpResponse<String> unauthorized = get("/api/trips/123");
        HttpResponse<String> hidden = get("/internal/drivers/nearby");

        for (HttpResponse<String> response : new HttpResponse[] {unauthorized, hidden}) {
            String header = response.headers().firstValue("X-Request-Id").orElseThrow();
            assertThat(JsonMapper.shared().readTree(response.body()).get("requestId").asString()).isEqualTo(header);
        }
    }
}
