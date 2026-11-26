package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.driver.app.DriverProfiles;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile.Vehicle;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import io.github.alokjaiswal075.ridegrid.driver.infra.LiveDriverStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class AdminDriversIT extends DriverIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    LiveDriverStore live;

    @Autowired
    DriverProfiles profiles;

    @Autowired
    DriverProfileRepository profileRepository;

    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void clean() {
        new RedisDriverTestSupport(redis).clear();
        profileRepository.deleteAll();
    }

    @Test
    void anAdminSeesEveryDriverOnTheMapWithStateAndName() throws Exception {
        UUID ravi = UUID.randomUUID();
        profiles.save(ravi, "Ravi", new Vehicle("Maruti", "Dzire", "White", "KA01AB1234"));
        live.online(ravi, new GeoPoint(12.97, 77.59));
        UUID imran = UUID.randomUUID();
        profiles.save(imran, "Imran", new Vehicle("Hyundai", "Aura", "Grey", "KA05CD9876"));
        live.online(imran, new GeoPoint(12.93, 77.62));
        UUID trip = UUID.randomUUID();
        UUID offer = UUID.randomUUID();
        live.hold(imran, offer, trip, Duration.ofSeconds(20), Duration.ofSeconds(60));
        live.confirm(imran, offer, trip);
        UUID gone = UUID.randomUUID();
        live.online(gone, new GeoPoint(12.95, 77.60));
        live.offline(gone);

        mvc.perform(get("/api/admin/drivers").with(TestJwts.as(UUID.randomUUID(), "ADMIN", "Admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].name", containsInAnyOrder("Ravi", "Imran")))
                .andExpect(jsonPath("$[?(@.name == 'Imran')].state").value("ON_TRIP"))
                .andExpect(jsonPath("$[?(@.name == 'Imran')].tripId").value(trip.toString()))
                .andExpect(jsonPath("$[?(@.name == 'Ravi')].state").value("AVAILABLE"))
                .andExpect(jsonPath("$[?(@.name == 'Ravi')].lastSeenAt").isNotEmpty());
    }

    @Test
    void onlyAdminsMaySeeTheMap() throws Exception {
        mvc.perform(get("/api/admin/drivers").with(TestJwts.driver(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }
}
