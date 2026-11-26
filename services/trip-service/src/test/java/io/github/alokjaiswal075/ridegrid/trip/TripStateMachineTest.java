package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.contracts.Money;
import io.github.alokjaiswal075.ridegrid.trip.domain.CancelledBy;
import io.github.alokjaiswal075.ridegrid.trip.domain.IllegalTransitionException;
import io.github.alokjaiswal075.ridegrid.trip.domain.NotTripParticipantException;
import io.github.alokjaiswal075.ridegrid.trip.domain.Trip;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every action from every status: the legal ones land where they should, every other one is refused. */
class TripStateMachineTest {

    private static final UUID DRIVER = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Instant T0 = Instant.parse("2026-11-26T10:00:00Z");

    /** Each action, applied by the trip's own driver where a driver is needed. */
    private static final Map<String, BiConsumer<Trip, Instant>> ACTIONS = Map.ofEntries(
            entry("assign", (trip, now) -> trip.assignDriver(DRIVER, "Ravi", "White Maruti Dzire · KA01AB1234", now)),
            entry("arrive", (trip, now) -> trip.markArrived(DRIVER, now)),
            entry("start", (trip, now) -> trip.start(DRIVER, now)),
            entry("complete", (trip, now) -> trip.complete(DRIVER, now)),
            entry("rider cancels", (trip, now) -> trip.cancel(CancelledBy.RIDER, "changed plans", now)),
            entry("driver cancels", (trip, now) -> trip.cancel(CancelledBy.DRIVER, "flat tyre", now)),
            entry("system cancels", (trip, now) -> trip.cancel(CancelledBy.SYSTEM, "stale", now)),
            entry("unfulfilled", (trip, now) -> trip.markUnfulfilled(now)));

    /** The one legal outcome of each action, from each status where it is allowed. */
    private static final Map<String, Map<TripStatus, TripStatus>> LEGAL = Map.ofEntries(
            entry("assign", Map.of(TripStatus.REQUESTED, TripStatus.DRIVER_ASSIGNED)),
            entry("arrive", Map.of(TripStatus.DRIVER_ASSIGNED, TripStatus.DRIVER_ARRIVED)),
            entry("start", Map.of(TripStatus.DRIVER_ARRIVED, TripStatus.IN_PROGRESS)),
            entry("complete", Map.of(TripStatus.IN_PROGRESS, TripStatus.COMPLETED)),
            entry("rider cancels", cancellableFrom(TripStatus.REQUESTED, TripStatus.DRIVER_ASSIGNED,
                    TripStatus.DRIVER_ARRIVED)),
            entry("driver cancels", cancellableFrom(TripStatus.DRIVER_ASSIGNED, TripStatus.DRIVER_ARRIVED)),
            entry("system cancels", cancellableFrom(TripStatus.REQUESTED, TripStatus.DRIVER_ASSIGNED,
                    TripStatus.DRIVER_ARRIVED)),
            entry("unfulfilled", Map.of(TripStatus.REQUESTED, TripStatus.UNFULFILLED)));

    static List<Arguments> everyActionFromEveryStatus() {
        List<Arguments> cases = new ArrayList<>();
        for (TripStatus from : TripStatus.values()) {
            for (String action : ACTIONS.keySet()) {
                cases.add(Arguments.of(from, action));
            }
        }
        return cases;
    }

    @ParameterizedTest(name = "{1} from {0}")
    @MethodSource("everyActionFromEveryStatus")
    void eachActionIsAllowedExactlyWhereTheLifecycleSays(TripStatus from, String action) {
        Trip trip = tripIn(from);
        TripStatus expected = LEGAL.get(action).get(from);

        if (expected != null) {
            ACTIONS.get(action).accept(trip, T0.plusSeconds(100));
            assertThat(trip.status()).isEqualTo(expected);
        } else {
            assertThatThrownBy(() -> ACTIONS.get(action).accept(trip, T0.plusSeconds(100)))
                    .isInstanceOf(IllegalTransitionException.class);
            assertThat(trip.status()).as("a refused move changes nothing").isEqualTo(from);
        }
    }

    @Test
    void aTripInProgressCanOnlyComplete() {
        Set<String> allowed = new HashSet<>();
        for (String action : ACTIONS.keySet()) {
            if (LEGAL.get(action).containsKey(TripStatus.IN_PROGRESS)) {
                allowed.add(action);
            }
        }
        assertThat(allowed).containsExactly("complete");
    }

    @Test
    void terminalStatusesAllowNothing() {
        for (TripStatus terminal : EnumSet.of(TripStatus.COMPLETED, TripStatus.CANCELLED, TripStatus.UNFULFILLED)) {
            assertThat(terminal.isTerminal()).isTrue();
            for (String action : ACTIONS.keySet()) {
                assertThat(LEGAL.get(action)).doesNotContainKey(terminal);
            }
        }
    }

    @Test
    void eachStepRecordsItsTime() {
        Trip trip = tripIn(TripStatus.REQUESTED);
        trip.assignDriver(DRIVER, "Ravi", "White Maruti Dzire · KA01AB1234", T0.plusSeconds(10));
        trip.markArrived(DRIVER, T0.plusSeconds(20));
        trip.start(DRIVER, T0.plusSeconds(30));
        trip.complete(DRIVER, T0.plusSeconds(40));

        assertThat(trip.assignedAt()).isEqualTo(T0.plusSeconds(10));
        assertThat(trip.arrivedAt()).isEqualTo(T0.plusSeconds(20));
        assertThat(trip.startedAt()).isEqualTo(T0.plusSeconds(30));
        assertThat(trip.completedAt()).isEqualTo(T0.plusSeconds(40));
        assertThat(trip.endedAt()).isEqualTo(T0.plusSeconds(40));
        assertThat(trip.driverName()).isEqualTo("Ravi");
        assertThat(trip.updatedAt()).isEqualTo(T0.plusSeconds(40));
    }

    @Test
    void aCancellationRecordsWhoAndWhy() {
        Trip trip = tripIn(TripStatus.DRIVER_ASSIGNED);

        trip.cancel(CancelledBy.RIDER, "  found another ride  ", T0.plusSeconds(50));

        assertThat(trip.cancelledBy()).isEqualTo(CancelledBy.RIDER);
        assertThat(trip.cancelReason()).isEqualTo("found another ride");
        assertThat(trip.endedAt()).isEqualTo(T0.plusSeconds(50));
    }

    @Test
    void onlyTheAssignedDriverMovesTheTrip() {
        Trip trip = tripIn(TripStatus.DRIVER_ASSIGNED);
        UUID stranger = UUID.randomUUID();

        assertThatThrownBy(() -> trip.markArrived(stranger, T0)).isInstanceOf(NotTripParticipantException.class);
        assertThat(trip.status()).isEqualTo(TripStatus.DRIVER_ASSIGNED);
    }

    private static Map<TripStatus, TripStatus> cancellableFrom(TripStatus... statuses) {
        Map<TripStatus, TripStatus> moves = new EnumMap<>(TripStatus.class);
        for (TripStatus status : statuses) {
            moves.put(status, TripStatus.CANCELLED);
        }
        return moves;
    }

    /** Builds a trip in the given status by walking the legal path to it. */
    private static Trip tripIn(TripStatus status) {
        Trip trip = Trip.request(UUID.randomUUID(), new GeoPoint(12.97, 77.59), new GeoPoint(12.93, 77.62), 6_100,
                880, Money.inr(13_500), new BigDecimal("1.00"), T0);
        Instant now = T0.plusSeconds(1);
        switch (status) {
            case REQUESTED -> { }
            case UNFULFILLED -> trip.markUnfulfilled(now);
            case CANCELLED -> trip.cancel(CancelledBy.RIDER, null, now);
            default -> {
                trip.assignDriver(DRIVER, "Ravi", "White Maruti Dzire · KA01AB1234", now);
                if (status == TripStatus.DRIVER_ASSIGNED) {
                    break;
                }
                trip.markArrived(DRIVER, now);
                if (status == TripStatus.DRIVER_ARRIVED) {
                    break;
                }
                trip.start(DRIVER, now);
                if (status == TripStatus.COMPLETED) {
                    trip.complete(DRIVER, now);
                }
            }
        }
        assertThat(trip.status()).isEqualTo(status);
        return trip;
    }
}
