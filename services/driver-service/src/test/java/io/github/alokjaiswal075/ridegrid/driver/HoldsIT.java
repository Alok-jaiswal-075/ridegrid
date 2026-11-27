package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverKeys;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.HoldResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** hold.lua, release.lua and confirm.lua: the compare-and-set steps that keep a driver on one offer at a time. */
@AutoConfigureMockMvc
class HoldsIT extends DriverIntegrationTest {

    private static final GeoPoint HERE = new GeoPoint(12.9756, 77.6050);
    private static final Duration TTL = Duration.ofSeconds(20);
    private static final Duration STALE_AFTER = Duration.ofSeconds(60);

    @Autowired
    LiveDriverStore live;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    MockMvc mvc;

    private RedisDriverTestSupport keys;
    private final UUID driver = UUID.randomUUID();
    private final UUID offer = UUID.randomUUID();
    private final UUID trip = UUID.randomUUID();

    @BeforeEach
    void anAvailableDriver() {
        keys = new RedisDriverTestSupport(redis);
        keys.clear();
        live.online(driver, HERE);
    }

    @Test
    void holdingTakesTheDriverOutOfTheSearchUntilADeadline() {
        assertThat(hold(offer)).isEqualTo(HoldResult.HELD);

        assertThat(live.state(driver)).isEqualTo(DriverState.held(offer, trip));
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).isNull();
        assertThat(keys.position(DriverKeys.ONLINE, driver)).as("still on the map").isNotNull();
        assertThat(keys.holdDeadline(driver)).isCloseTo(keys.redisNowMillis() + 20_000.0, within(2_000.0));
    }

    @Test
    void aHeldDriverCannotBeHeldForAnotherOffer() {
        hold(offer);

        assertThat(hold(UUID.randomUUID())).isEqualTo(HoldResult.NOT_AVAILABLE);
        assertThat(live.state(driver)).isEqualTo(DriverState.held(offer, trip));
    }

    @Test
    void anOfflineDriverCannotBeHeld() {
        live.offline(driver);

        assertThat(hold(offer)).isEqualTo(HoldResult.OFFLINE);
    }

    @Test
    void aDriverWhoStoppedPingingCannotBeHeldEvenBeforeTheSweep() {
        keys.lastSeenAgo(driver, 61_000);

        assertThat(hold(offer)).isEqualTo(HoldResult.STALE);
        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
    }

    @Test
    void twentyDispatchersRacingForOneDriverProduceExactlyOneHold() throws Exception {
        int racers = 20;
        List<UUID> offers = new ArrayList<>();
        List<Future<HoldResult>> results = new ArrayList<>();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < racers; i++) {
                UUID racingOffer = UUID.randomUUID();
                offers.add(racingOffer);
                results.add(threads.submit(() -> {
                    start.await();
                    return live.hold(driver, racingOffer, trip, TTL, STALE_AFTER);
                }));
            }
            start.countDown();
        }

        List<UUID> winners = new ArrayList<>();
        for (int i = 0; i < racers; i++) {
            HoldResult result = results.get(i).get();
            if (result == HoldResult.HELD) {
                winners.add(offers.get(i));
            } else {
                assertThat(result).isEqualTo(HoldResult.NOT_AVAILABLE);
            }
        }
        assertThat(winners).hasSize(1);
        assertThat(live.state(driver)).isEqualTo(DriverState.held(winners.getFirst(), trip));
    }

    @Test
    void releasingPutsTheDriverBackWhereTheyWere() {
        hold(offer);

        assertThat(live.release(driver, offer)).isTrue();

        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).isNotNull();
        assertThat(keys.holdDeadline(driver)).isNull();
    }

    @Test
    void aLateReleaseForAnOldOfferCannotFreeANewerHold() {
        hold(offer);
        live.release(driver, offer);
        UUID newer = UUID.randomUUID();
        hold(newer);

        assertThat(live.release(driver, offer)).isFalse();

        assertThat(live.state(driver)).isEqualTo(DriverState.held(newer, trip));
    }

    @Test
    void confirmingTurnsTheHoldIntoTheTrip() {
        hold(offer);

        assertThat(live.confirm(driver, offer, trip)).isTrue();

        assertThat(live.state(driver)).isEqualTo(DriverState.onTrip(trip));
        assertThat(keys.holdDeadline(driver)).isNull();
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).isNull();
    }

    @Test
    void aRetriedConfirmForTheSameTripSucceedsAgain() {
        hold(offer);
        assertThat(live.confirm(driver, offer, trip)).isTrue();

        assertThat(live.confirm(driver, offer, trip)).as("the first answer was lost; the retry").isTrue();
        assertThat(live.confirm(driver, UUID.randomUUID(), UUID.randomUUID())).as("another trip").isFalse();
        assertThat(live.state(driver)).isEqualTo(DriverState.onTrip(trip));
    }

    @Test
    void aHoldThatIsGoneCannotBeConfirmed() {
        hold(offer);

        assertThat(live.confirm(driver, offer, UUID.randomUUID())).as("another trip").isFalse();
        live.release(driver, offer);
        assertThat(live.confirm(driver, offer, trip)).as("after release").isFalse();
        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
    }

    @Test
    void theInternalApiSpeaksHoldReleaseAndConfirm() throws Exception {
        String holdBody = """
                {"offerId": "%s", "tripId": "%s", "ttlSeconds": 20}
                """.formatted(offer, trip);
        mvc.perform(internal(post("/internal/drivers/{id}/holds", driver)).content(holdBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.held").value(true));
        mvc.perform(internal(post("/internal/drivers/{id}/holds", driver))
                        .content(holdBody.replace(offer.toString(), UUID.randomUUID().toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.held").value(false))
                .andExpect(jsonPath("$.reason").value("NOT_AVAILABLE"));

        mvc.perform(internal(post("/internal/drivers/{id}/holds/{offer}/confirm", driver, UUID.randomUUID()))
                        .content("{\"tripId\": \"%s\"}".formatted(trip)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HOLD_LOST"));
        mvc.perform(internal(delete("/internal/drivers/{id}/holds/{offer}", driver, offer)))
                .andExpect(status().isNoContent());
        mvc.perform(internal(delete("/internal/drivers/{id}/holds/{offer}", driver, offer)))
                .andExpect(status().isNoContent());
        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
    }

    private HoldResult hold(UUID forOffer) {
        return live.hold(driver, forOffer, trip, TTL, STALE_AFTER);
    }

    private static MockHttpServletRequestBuilder internal(MockHttpServletRequestBuilder request) {
        return request.header("X-Internal-Token", INTERNAL_TOKEN).contentType(MediaType.APPLICATION_JSON);
    }
}
