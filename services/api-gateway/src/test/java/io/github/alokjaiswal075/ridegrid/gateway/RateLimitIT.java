package io.github.alokjaiswal075.ridegrid.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Token buckets in Redis. A burst is sent concurrently and timed, and the test allows what the bucket permits in that
 * time: the burst capacity, plus one refill for every clock second the burst touched. (The gateway's Redis script
 * refills by whole seconds, so a 200 ms burst that crosses a second boundary already gets a full second's refill.)
 * That holds on a fast laptop and on a slow CI runner alike, where fixed bounds didn't.
 */
class RateLimitIT extends GatewayIntegrationTest {

    @BeforeEach
    void emptyTheBuckets() throws Exception {
        REDIS.execInContainer("redis-cli", "FLUSHALL");
    }

    @Test
    void loginAttemptsFromOneAddressAreCappedAtFiveInABurst() {
        Burst burst = burst(15, () -> request("/api/auth/token")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")));

        burst.assertLimitedTo(5, 1);
        HttpResponse<String> refused = burst.first(429);
        assertThat(refused.headers().firstValue("X-RateLimit-Remaining")).hasValue("0");
        assertThat(burst.first(200).headers().firstValue("X-RateLimit-Burst-Capacity")).hasValue("5");
    }

    @Test
    void eachSignedInUserHasTheirOwnBucket() throws Exception {
        String busy = TestTokens.valid(UUID.randomUUID(), "RIDER");
        String other = TestTokens.valid(UUID.randomUUID(), "RIDER");

        Burst burst = burst(150, () -> request("/api/trips/123").header("Authorization", "Bearer " + busy).GET());

        burst.assertLimitedTo(40, 20);
        assertThat(get("/api/trips/123", other).statusCode()).as("another user is not affected").isEqualTo(200);
    }

    @Test
    void locationPingsHaveTheirOwnTighterLimitThatLeavesOtherRoutesAlone() throws Exception {
        String driver = TestTokens.valid(UUID.randomUUID(), "DRIVER");

        Burst pings = burst(60, () -> request("/api/drivers/me/location")
                .header("Authorization", "Bearer " + driver)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"lat\":12.97,\"lng\":77.59}")));

        pings.assertLimitedTo(10, 5);
        assertThat(get("/api/drivers/me", driver).statusCode()).isEqualTo(200);
    }

    /** Concurrent responses and how long the whole burst took. */
    record Burst(List<HttpResponse<String>> responses, Duration took) {

        int count(int status) {
            return (int) responses.stream().filter(response -> response.statusCode() == status).count();
        }

        HttpResponse<String> first(int status) {
            return responses.stream().filter(response -> response.statusCode() == status).findFirst().orElseThrow();
        }

        /** The whole burst capacity was honoured, and no more passed than the refill allows. */
        void assertLimitedTo(int burstCapacity, int perSecond) {
            int secondsTouched = (int) Math.ceil(took.toMillis() / 1000.0) + 1;
            int allowedAtMost = burstCapacity + perSecond * secondsTouched;
            assertThat(count(200))
                    .as("burst %d, refill %d/s over %d ms", burstCapacity, perSecond, took.toMillis())
                    .isBetween(burstCapacity, allowedAtMost);
            if (responses.size() > allowedAtMost) {
                assertThat(count(429)).as("everything over the limit is refused")
                        .isEqualTo(responses.size() - count(200));
            }
        }
    }

    /** Sends {@code n} copies of a request at once and waits for all the answers. */
    private Burst burst(int n, Supplier<HttpRequest.Builder> request) {
        long start = System.nanoTime();
        List<CompletableFuture<HttpResponse<String>>> inFlight = IntStream.range(0, n)
                .mapToObj(i -> http.sendAsync(request.get().build(), HttpResponse.BodyHandlers.ofString()))
                .toList();
        List<HttpResponse<String>> responses = inFlight.stream().map(CompletableFuture::join).toList();
        return new Burst(responses, Duration.ofNanos(System.nanoTime() - start));
    }
}
