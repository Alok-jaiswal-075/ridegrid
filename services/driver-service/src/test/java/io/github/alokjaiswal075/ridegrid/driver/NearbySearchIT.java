package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverProfiles;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverSearch;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile.Vehicle;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverState;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverKeys;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore.NearbyDriver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** nearby.lua and the internal endpoints dispatch calls. */
@AutoConfigureMockMvc
class NearbySearchIT extends DriverIntegrationTest {

    private static final GeoPoint PICKUP = new GeoPoint(12.9756, 77.6050);
    /** About 111 m of latitude per 0.001 degree. */
    private static final double DEG_PER_KM = 0.009;

    @Autowired
    LiveDriverStore live;

    @Autowired
    DriverSearch search;

    @Autowired
    DriverProfiles profiles;

    @Autowired
    DriverProfileRepository profileRepository;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    MockMvc mvc;

    private RedisDriverTestSupport keys;

    @BeforeEach
    void clean() {
        keys = new RedisDriverTestSupport(redis);
        keys.clear();
        profileRepository.deleteAll();
    }

    @Test
    void availableFreshDriversInsideTheRadiusComeBackNearestFirst() {
        UUID twoKm = onlineAt(2.0);
        UUID halfKm = onlineAt(0.5);
        UUID oneKm = onlineAt(1.0);
        onlineAt(5.0);

        List<NearbyDriver> found = search.nearby(PICKUP, 3, 10);

        assertThat(found).extracting(NearbyDriver::driverId).containsExactly(halfKm, oneKm, twoKm);
        assertThat(found.getFirst().distanceMeters()).isCloseTo(500, within(20));
        assertThat(found.getFirst().position().lat()).isCloseTo(PICKUP.lat() + 0.5 * DEG_PER_KM, within(1e-4));
    }

    @Test
    void theLimitKeepsOnlyTheNearest() {
        UUID nearest = onlineAt(0.3);
        UUID second = onlineAt(0.6);
        onlineAt(0.9);

        assertThat(search.nearby(PICKUP, 3, 2)).extracting(NearbyDriver::driverId).containsExactly(nearest, second);
    }

    @Test
    void heldAndSilentDriversAreNeverOffered() {
        UUID held = onlineAt(0.2);
        keys.setState(held, DriverState.held(UUID.randomUUID(), UUID.randomUUID()));
        redis.opsForZSet().remove(DriverKeys.AVAILABLE, held.toString());
        UUID silent = onlineAt(0.4);
        keys.lastSeenAgo(silent, 61_000);
        UUID fresh = onlineAt(0.8);

        assertThat(search.nearby(PICKUP, 3, 10)).extracting(NearbyDriver::driverId).containsExactly(fresh);
    }

    @Test
    void dispatchCallsItWithTheInternalToken() throws Exception {
        UUID driver = onlineAt(1.0);

        mvc.perform(get("/internal/drivers/nearby")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .param("lat", "12.9756").param("lng", "77.6050").param("radiusKm", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].driverId").value(driver.toString()))
                .andExpect(jsonPath("$[0].distanceMeters").isNumber());
    }

    @Test
    void withoutTheInternalTokenTheSearchIsRefused() throws Exception {
        // A user's bearer token means nothing on /internal: that chain only reads X-Internal-Token
        mvc.perform(get("/internal/drivers/nearby")
                        .header("Authorization", "Bearer some-user-token")
                        .param("lat", "12.9756").param("lng", "77.6050").param("radiusKm", "3"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anOversizedSearchIsRefused() throws Exception {
        mvc.perform(get("/internal/drivers/nearby")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .param("lat", "12.9756").param("lng", "77.6050").param("radiusKm", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("radiusKm"));
    }

    @Test
    void dispatchReadsTheDriverAndVehicleForTheRider() throws Exception {
        UUID driverId = UUID.randomUUID();
        profiles.save(driverId, "Ravi", new Vehicle("Maruti", "Dzire", "White", "KA01AB1234"));

        mvc.perform(get("/internal/drivers/{id}", driverId).header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Ravi"))
                .andExpect(jsonPath("$.vehicle.summary").value("White Maruti Dzire · KA01AB1234"));
        mvc.perform(get("/internal/drivers/{id}", UUID.randomUUID()).header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DRIVER_NOT_FOUND"));
    }

    /** Puts a new available driver this many km due north of the pickup. */
    private UUID onlineAt(double kmNorth) {
        UUID driver = UUID.randomUUID();
        live.online(driver, new GeoPoint(PICKUP.lat() + kmNorth * DEG_PER_KM, PICKUP.lng()));
        return driver;
    }
}
