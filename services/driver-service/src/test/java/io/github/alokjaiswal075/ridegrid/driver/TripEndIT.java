package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.DriverInfo;
import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverKeys;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** end-trip.lua, and the Kafka listener that runs it when trip-service says a trip is over. */
class TripEndIT extends DriverIntegrationTest {

    private static final GeoPoint HERE = new GeoPoint(12.9756, 77.6050);
    private static final Duration STALE_AFTER = Duration.ofSeconds(60);

    @Autowired
    LiveDriverStore live;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    EventCodec codec;

    private RedisDriverTestSupport keys;
    private final UUID driver = UUID.randomUUID();
    private final UUID offer = UUID.randomUUID();
    private final UUID trip = UUID.randomUUID();

    @BeforeEach
    void aDriverOnTheTrip() {
        keys = new RedisDriverTestSupport(redis);
        keys.clear();
        live.online(driver, HERE);
        live.hold(driver, offer, trip, Duration.ofSeconds(20), STALE_AFTER);
    }

    @Test
    void anOnlineDriverIsAvailableAgainAfterTheTrip() {
        live.confirm(driver, offer, trip);

        assertThat(live.endTrip(driver, trip, STALE_AFTER)).isTrue();

        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).as("searchable again").isNotNull();
    }

    @Test
    void aDriverWhoWentSilentDuringTheTripEndsUpOffline() {
        live.confirm(driver, offer, trip);
        keys.lastSeenAgo(driver, 61_000);

        live.endTrip(driver, trip, STALE_AFTER);

        assertThat(live.state(driver).status()).isEqualTo(DriverStatus.OFFLINE);
        assertThat(keys.position(DriverKeys.ONLINE, driver)).isNull();
        assertThat(keys.position(DriverKeys.AVAILABLE, driver)).isNull();
    }

    @Test
    void aDriverWhoWentOfflineMidTripStaysOfflineAfterIt() {
        live.confirm(driver, offer, trip);
        live.offline(driver);

        assertThat(live.endTrip(driver, trip, STALE_AFTER)).isTrue();

        assertThat(live.state(driver).status()).isEqualTo(DriverStatus.OFFLINE);
    }

    @Test
    void aCancelThatArrivesBeforeTheConfirmStillFreesTheDriver() {
        assertThat(live.endTrip(driver, trip, STALE_AFTER)).isTrue();

        assertThat(live.state(driver)).isEqualTo(DriverState.AVAILABLE);
        assertThat(keys.holdDeadline(driver)).isNull();
        assertThat(live.confirm(driver, offer, trip)).as("the late confirm finds nothing").isFalse();
    }

    @Test
    void anotherTripsEndAndARepeatChangeNothing() {
        live.confirm(driver, offer, trip);

        assertThat(live.endTrip(driver, UUID.randomUUID(), STALE_AFTER)).isFalse();
        assertThat(live.state(driver)).isEqualTo(DriverState.onTrip(trip));

        assertThat(live.endTrip(driver, trip, STALE_AFTER)).isTrue();
        live.hold(driver, UUID.randomUUID(), UUID.randomUUID(), Duration.ofSeconds(20), STALE_AFTER);
        assertThat(live.endTrip(driver, trip, STALE_AFTER)).as("a repeated event can't free the next trip").isFalse();
    }

    @Test
    void aCompletedTripEventFromKafkaFreesTheDriver() {
        live.confirm(driver, offer, trip);

        publish(EventTypes.TRIP_COMPLETED, driver);

        await().atMost(Duration.ofSeconds(20)).until(() -> live.state(driver).equals(DriverState.AVAILABLE));
    }

    @Test
    void anEventWithoutADriverIsIgnoredAndTheNextOneStillArrives() {
        live.confirm(driver, offer, trip);

        publish(EventTypes.TRIP_UNFULFILLED, null);
        publish(EventTypes.TRIP_CANCELLED, driver);

        await().atMost(Duration.ofSeconds(20)).until(() -> live.state(driver).equals(DriverState.AVAILABLE));
    }

    private void publish(String eventType, UUID driverId) {
        DriverInfo info = driverId == null ? null : new DriverInfo("Ravi", "White Maruti Dzire · KA01AB1234");
        var snapshot = new TripSnapshot(trip, UUID.randomUUID(), driverId, "COMPLETED", HERE,
                new GeoPoint(12.9352, 77.6245), Money.inr(18_500), new BigDecimal("1.00"), info, null, null);
        var envelope = EventEnvelope.create(eventType, trip.toString(), snapshot, Instant.now());
        kafka.send(Topics.TRIP_EVENTS, trip.toString(), codec.encode(envelope));
    }
}
