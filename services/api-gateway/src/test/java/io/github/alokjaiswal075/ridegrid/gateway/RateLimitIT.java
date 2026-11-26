package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Token buckets in Redis. Bursts are sent back to back, so a bucket refills by at most a token or two meanwhile;
 * the assertions leave room for that instead of depending on timing.
 */
class RateLimitIT extends GatewayIntegrationTest {

    @BeforeEach
    void emptyTheBuckets() throws Exception {
        REDIS.execInContainer("redis-cli", "FLUSHALL");
    }

    @Test
    void loginAttemptsFromOneAddressAreCappedAtFiveInABurst() throws Exception {
        List<HttpResponse<String>> responses = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            responses.add(send(request("/api/auth/token")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))));
        }

        assertThat(count(responses, 200)).isBetween(5, 6);
        HttpResponse<String> refused = responses.stream().filter(r -> r.statusCode() == 429).findFirst().orElseThrow();
        assertThat(refused.headers().firstValue("X-RateLimit-Remaining")).hasValue("0");
        assertThat(responses.getFirst().headers().firstValue("X-RateLimit-Burst-Capacity")).hasValue("5");
    }

    @Test
    void eachSignedInUserHasTheirOwnBucket() throws Exception {
        String busy = TestTokens.valid(UUID.randomUUID(), "RIDER");
        String other = TestTokens.valid(UUID.randomUUID(), "RIDER");

        List<HttpResponse<String>> responses = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            responses.add(get("/api/trips/123", busy));
        }

        assertThat(count(responses, 429)).as("a burst over 40 is cut off").isPositive();
        assertThat(get("/api/trips/123", other).statusCode()).as("another user is not affected").isEqualTo(200);
    }

    @Test
    void locationPingsHaveTheirOwnTighterLimitThatLeavesOtherRoutesAlone() throws Exception {
        String driver = TestTokens.valid(UUID.randomUUID(), "DRIVER");

        List<HttpResponse<String>> pings = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            pings.add(send(request("/api/drivers/me/location")
                    .header("Authorization", "Bearer " + driver)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"lat\":12.97,\"lng\":77.59}"))));
        }

        assertThat(count(pings, 200)).isBetween(10, 12);
        assertThat(get("/api/drivers/me", driver).statusCode()).isEqualTo(200);
    }

    private static int count(List<HttpResponse<String>> responses, int status) {
        return (int) responses.stream().filter(response -> response.statusCode() == status).count();
    }
}
