package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.EventEnvelope;
import io.github.alokjaiswal075.ridegrid.contracts.EventTypes;
import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Topics;
import io.github.alokjaiswal075.ridegrid.contracts.TripSnapshot;
import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import io.github.alokjaiswal075.ridegrid.trip.app.TripRequests;
import io.github.alokjaiswal075.ridegrid.trip.infra.TripRepository;
import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A requested trip reaches Kafka through the outbox; a refused request leaves no event behind. */
class TripEventsIT extends TripIntegrationTest {

    private static final GeoPoint FROM = new GeoPoint(12.9756, 77.6050);
    private static final GeoPoint TO = new GeoPoint(12.9352, 77.6245);

    @Autowired
    TripRequests requests;

    @Autowired
    Quotes quotes;

    @Autowired
    TripRepository trips;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventCodec codec;

    @BeforeEach
    void clean() {
        trips.deleteAll();
    }

    @Test
    void aRequestedTripIsAnnouncedOnTheTripTopic() {
        UUID rider = UUID.randomUUID();
        UUID quote = quotes.quote(rider, FROM, TO).quoteId();

        UUID tripId = requests.request(rider, "key-1", quote).trip().id();

        ConsumerRecord<String, String> record = KafkaTestRecords.awaitRecord(Topics.TRIP_EVENTS,
                r -> tripId.toString().equals(r.key()));
        EventEnvelope<?> envelope = codec.decode(record.value()).orElseThrow();
        assertThat(envelope.eventType()).isEqualTo(EventTypes.TRIP_REQUESTED);
        TripSnapshot snapshot = (TripSnapshot) envelope.payload();
        assertThat(snapshot.tripId()).isEqualTo(tripId);
        assertThat(snapshot.riderId()).isEqualTo(rider);
        assertThat(snapshot.status()).isEqualTo("REQUESTED");
        assertThat(snapshot.pickup()).isEqualTo(FROM);
        assertThat(snapshot.driverId()).isNull();
    }

    @Test
    void aRefusedRequestWritesNoEvent() {
        UUID rider = UUID.randomUUID();
        requests.request(rider, "key-1", quotes.quote(rider, FROM, TO).quoteId());
        int before = outboxRowsFor(rider);

        assertThatThrownBy(() -> requests.request(rider, "key-2", quotes.quote(rider, TO, FROM).quoteId()))
                .isInstanceOf(ApiException.class);

        assertThat(outboxRowsFor(rider)).as("the second request rolled back with its event").isEqualTo(before);
    }

    private int outboxRowsFor(UUID rider) {
        return jdbc.sql("SELECT count(*) FROM outbox_events WHERE payload -> 'payload' ->> 'riderId' = ?")
                .param(rider.toString())
                .query(Integer.class)
                .single();
    }
}
