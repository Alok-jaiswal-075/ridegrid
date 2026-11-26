package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Token buckets in Redis. Each burst is sent concurrently, so it lands well inside one refill period even on a slow
 * CI runner (sent one by one, a slow machine refills the bucket while the burst is still going). The bounds still
 * leave a token or two of room for refill.
 */
class RateLimitIT extends GatewayIntegrationTest {

    @BeforeEach
    void emptyTheBuckets() throws Exception {
        REDIS.execInContainer("redis-cli", "FLUSHALL");
    }

    @Test
    void loginAttemptsFromOneAddressAreCappedAtFiveInABurst() {
        List<HttpResponse<String>> responses = burst(10, () -> request("/api/auth/token")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")));

        assertThat(count(responses, 200)).isBetween(5, 7);
        assertThat(count(responses, 429)).isPositive();
        HttpResponse<String> refused = responses.stream().filter(r -> r.statusCode() == 429).findFirst().orElseThrow();
        assertThat(refused.headers().firstValue("X-RateLimit-Remaining")).hasValue("0");
        HttpResponse<String> allowed = responses.stream().filter(r -> r.statusCode() == 200).findFirst().orElseThrow();
        assertThat(allowed.headers().firstValue("X-RateLimit-Burst-Capacity")).hasValue("5");
    }

    @Test
    void eachSignedInUserHasTheirOwnBucket() throws Exception {
        String busy = TestTokens.valid(UUID.randomUUID(), "RIDER");
        String other = TestTokens.valid(UUID.randomUUID(), "RIDER");

        List<HttpResponse<String>> responses = burst(100, () -> request("/api/trips/123")
                .header("Authorization", "Bearer " + busy)
                .GET());

        assertThat(count(responses, 200)).as("the burst of 40 is honoured").isBetween(40, 60);
        assertThat(count(responses, 429)).as("and then cut off").isPositive();
        assertThat(get("/api/trips/123", other).statusCode()).as("another user is not affected").isEqualTo(200);
    }

    @Test
    void locationPingsHaveTheirOwnTighterLimitThatLeavesOtherRoutesAlone() throws Exception {
        String driver = TestTokens.valid(UUID.randomUUID(), "DRIVER");

        List<HttpResponse<String>> pings = burst(25, () -> request("/api/drivers/me/location")
                .header("Authorization", "Bearer " + driver)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"lat\":12.97,\"lng\":77.59}")));

        assertThat(count(pings, 200)).isBetween(10, 13);
        assertThat(count(pings, 429)).isPositive();
        assertThat(get("/api/drivers/me", driver).statusCode()).isEqualTo(200);
    }

    /** Sends {@code n} copies of a request at once and waits for all the answers. */
    private List<HttpResponse<String>> burst(int n, Supplier<HttpRequest.Builder> request) {
        List<CompletableFuture<HttpResponse<String>>> inFlight = IntStream.range(0, n)
                .mapToObj(i -> http.sendAsync(request.get().build(), HttpResponse.BodyHandlers.ofString()))
                .toList();
        return inFlight.stream().map(CompletableFuture::join).toList();
    }

    private static int count(List<HttpResponse<String>> responses, int status) {
        return (int) responses.stream().filter(response -> response.statusCode() == status).count();
    }
}
