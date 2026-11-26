package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.trip.domain.Quote;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Requesting a trip: one trip per Idempotency-Key, one active trip per rider, and only with a live quote. */
@AutoConfigureMockMvc
class TripRequestIT extends TripIntegrationTest {

    private static final GeoPoint MG_ROAD = new GeoPoint(12.9756, 77.6050);
    private static final GeoPoint KORAMANGALA = new GeoPoint(12.9352, 77.6245);

    @Autowired
    MockMvc mvc;

    @Autowired
    Quotes quotes;

    @Autowired
    TripRequests requests;

    @Autowired
    TripRepository trips;

    @Autowired
    StringRedisTemplate redis;

    private final UUID rider = UUID.randomUUID();

    @BeforeEach
    void clean() throws Exception {
        trips.deleteAll();
        REDIS.execInContainer("redis-cli", "FLUSHALL");
    }

    @Test
    void aRiderRequestsATripAtTheQuotedFare() throws Exception {
        Quote quote = quotes.quote(rider, MG_ROAD, KORAMANGALA);

        request(quote.quoteId(), "key-1")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.riderId").value(rider.toString()))
                .andExpect(jsonPath("$.fare.amount").value(quote.fare().amount()))
                .andExpect(jsonPath("$.distanceMeters").value(quote.distanceMeters()))
                .andExpect(jsonPath("$.driver").doesNotExist());
    }

    @Test
    void theSameKeyTwiceReturnsTheSameTrip() throws Exception {
        Quote quote = quotes.quote(rider, MG_ROAD, KORAMANGALA);
        String first = request(quote.quoteId(), "key-1").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String second = request(quote.quoteId(), "key-1").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonMapper.shared().readTree(second).get("id"))
                .isEqualTo(JsonMapper.shared().readTree(first).get("id"));
        assertThat(trips.count()).isEqualTo(1);
    }

    @Test
    void aKeyStillBeingWorkedOnIsAConflict() throws Exception {
        Quote quote = quotes.quote(rider, MG_ROAD, KORAMANGALA);
        redis.opsForValue().set("rg:idem:" + rider + ":key-1", "PENDING");

        request(quote.quoteId(), "key-1")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REQUEST_IN_PROGRESS"));
    }

    @Test
    void aMissingOrMalformedKeyIsRefused() throws Exception {
        Quote quote = quotes.quote(rider, MG_ROAD, KORAMANGALA);

        request(quote.quoteId(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        request(quote.quoteId(), "k".repeat(65))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void anExpiredOrForeignQuoteIsUnprocessableAndFreesTheKey() throws Exception {
        Quote someoneElses = quotes.quote(UUID.randomUUID(), MG_ROAD, KORAMANGALA);

        request(UUID.randomUUID(), "key-1")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUOTE_EXPIRED"));
        request(someoneElses.quoteId(), "key-1")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUOTE_EXPIRED"));

        Quote mine = quotes.quote(rider, MG_ROAD, KORAMANGALA);
        request(mine.quoteId(), "key-1").andExpect(status().isCreated());
    }

    @Test
    void aQuoteBuysOneTrip() throws Exception {
        Quote quote = quotes.quote(rider, MG_ROAD, KORAMANGALA);
        request(quote.quoteId(), "key-1").andExpect(status().isCreated());

        assertThat(quotes.find(rider, quote.quoteId())).isEmpty();
    }

    @Test
    void aSecondActiveTripIsRefused() throws Exception {
        request(quotes.quote(rider, MG_ROAD, KORAMANGALA).quoteId(), "key-1").andExpect(status().isCreated());

        request(quotes.quote(rider, KORAMANGALA, MG_ROAD).quoteId(), "key-2")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_TRIP_EXISTS"));
    }

    @Test
    void twoRequestsWithDifferentKeysRacingGiveOneTripAndOneConflict() throws Exception {
        UUID quoteA = quotes.quote(rider, MG_ROAD, KORAMANGALA).quoteId();
        UUID quoteB = quotes.quote(rider, KORAMANGALA, MG_ROAD).quoteId();

        List<Object> results = race(
                () -> requests.request(rider, "key-a", quoteA),
                () -> requests.request(rider, "key-b", quoteB));

        assertThat(results).filteredOn(TripRequests.Outcome.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(ApiException.class::isInstance)
                .singleElement()
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("ACTIVE_TRIP_EXISTS"));
        assertThat(trips.count()).isEqualTo(1);
    }

    @Test
    void oneKeySentManyTimesAtOnceCreatesOneTrip() throws Exception {
        UUID quote = quotes.quote(rider, MG_ROAD, KORAMANGALA).quoteId();
        List<Callable<Object>> copies = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            copies.add(() -> requests.request(rider, "same-key", quote));
        }

        List<Object> results = race(copies.toArray(Callable[]::new));

        assertThat(results).filteredOn(r -> r instanceof TripRequests.Outcome outcome && outcome.created()).hasSize(1);
        assertThat(results).filteredOn(ApiException.class::isInstance)
                .allSatisfy(e -> assertThat(((ApiException) e).code()).isEqualTo("REQUEST_IN_PROGRESS"));
        assertThat(trips.count()).isEqualTo(1);
    }

    @Test
    void onlyTheTripsOwnRiderSeesIt() throws Exception {
        String body = request(quotes.quote(rider, MG_ROAD, KORAMANGALA).quoteId(), "key-1")
                .andReturn().getResponse().getContentAsString();
        String tripId = JsonMapper.shared().readTree(body).get("id").asString();

        mvc.perform(get("/api/trips/{id}", tripId).with(TestJwts.rider(rider))).andExpect(status().isOk());
        mvc.perform(get("/api/trips/{id}", tripId).with(TestJwts.rider(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_FOUND"));
        mvc.perform(get("/api/trips/{id}", tripId).with(TestJwts.as(UUID.randomUUID(), "ADMIN", "Admin")))
                .andExpect(status().isOk());
    }

    private ResultActions request(UUID quoteId, String key) throws Exception {
        var request = post("/api/trips")
                .with(TestJwts.rider(rider))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quoteId\": \"%s\"}".formatted(quoteId));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    /** Runs the calls at the same moment and returns each result, or the exception it threw. */
    @SafeVarargs
    private static List<Object> race(Callable<Object>... calls) throws InterruptedException {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Callable<Object> call : calls) {
                futures.add(threads.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
        }
        List<Object> results = new ArrayList<>();
        for (Future<Object> future : futures) {
            try {
                results.add(future.get());
            } catch (ExecutionException e) {
                results.add(e.getCause());
            }
        }
        return results;
    }
}
