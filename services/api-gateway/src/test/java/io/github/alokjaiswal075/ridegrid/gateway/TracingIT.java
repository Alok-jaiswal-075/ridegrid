package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The gateway passes the trace on: the service it routes to receives a W3C traceparent, so the service's spans join
 * the same trace.
 */
class TracingIT extends GatewayIntegrationTest {

    /** version, trace id, parent span id, flags (01 sampled; 03 also marks the trace id as random) */
    private static final String TRACEPARENT = "00-[0-9a-f]{32}-[0-9a-f]{16}-0[0-3]";

    @Test
    void aRoutedRequestCarriesATraceToTheService() throws Exception {
        get("/api/trips/123", riderToken());

        String traceparent = backend("trip").lastRequest().headers().get("traceparent");
        assertThat(traceparent).matches(TRACEPARENT);
    }

    @Test
    void aTraceStartedByTheClientIsContinuedNotReplaced() throws Exception {
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        send(request("/api/trips/123")
                .header("Authorization", "Bearer " + riderToken())
                .header("traceparent", "00-" + traceId + "-00f067aa0ba902b7-01")
                .GET());

        String forwarded = backend("trip").lastRequest().headers().get("traceparent");
        assertThat(forwarded).matches(TRACEPARENT);
        assertThat(forwarded.substring(3, 35)).as("same trace id").isEqualTo(traceId);
        assertThat(forwarded).as("with the gateway's own span as parent").doesNotContain("00f067aa0ba902b7");
    }
}
