package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** What the Grafana dashboard reads from the gateway. */
class GatewayMetricsIT extends GatewayIntegrationTest {

    @Test
    void routedRequestsAreTimedPerRouteWithLatencyBuckets() throws Exception {
        get("/api/trips/123", riderToken());

        String metrics = http.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();

        // Buckets per route are what lets the p95 panel leave out the long-lived event streams
        assertThat(metrics).containsPattern("spring_cloud_gateway_requests_seconds_bucket\\{[^}]*routeId=\"trip\"");
    }
}
