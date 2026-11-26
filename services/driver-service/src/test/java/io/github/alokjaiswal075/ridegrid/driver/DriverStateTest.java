package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverStatus;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DriverStateTest {

    private static final UUID OFFER = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID TRIP = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @Test
    void everyStateSurvivesTheRedisEncoding() {
        for (DriverState state : new DriverState[] {
                DriverState.OFFLINE, DriverState.AVAILABLE, DriverState.held(OFFER, TRIP), DriverState.onTrip(TRIP)}) {
            assertThat(DriverState.parse(state.encode())).isEqualTo(state);
        }
    }

    @Test
    void theEncodingIsWhatTheLuaScriptsCompareAgainst() {
        assertThat(DriverState.held(OFFER, TRIP).encode()).isEqualTo("HELD:" + OFFER + ":" + TRIP);
        assertThat(DriverState.onTrip(TRIP).encode()).isEqualTo("ON_TRIP:" + TRIP);
        assertThat(DriverState.parse(null).status()).isEqualTo(DriverStatus.OFFLINE);
    }

    @Test
    void anInconsistentStateCannotBeBuilt() {
        assertThatThrownBy(() -> new DriverState(DriverStatus.HELD, null, TRIP))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DriverState(DriverStatus.AVAILABLE, null, TRIP))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DriverState.parse("PARKED")).isInstanceOf(IllegalArgumentException.class);
    }
}
