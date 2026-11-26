package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.driver.app.DriverProfiles;
import io.github.alokjaiswal075.ridegrid.driver.domain.DriverProfile.Vehicle;
import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A driver's shift over HTTP: profile first, then online, pings and offline. */
@AutoConfigureMockMvc
class AvailabilityIT extends DriverIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    DriverProfiles profiles;

    @Autowired
    DriverProfileRepository profileRepository;

    @Autowired
    StringRedisTemplate redis;

    private final UUID driverId = UUID.randomUUID();

    @BeforeEach
    void clean() {
        profileRepository.deleteAll();
        new RedisDriverTestSupport(redis).clear();
    }

    @Test
    void aDriverWithoutAProfileCannotGoOnline() throws Exception {
        position("/online", 12.97, 77.59)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROFILE_REQUIRED"));
    }

    @Test
    void aFullShiftOnlinePingAndOffline() throws Exception {
        profiles.save(driverId, "Ravi", new Vehicle("Maruti", "Dzire", "White", "KA01AB1234"));

        position("/online", 12.97, 77.59)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("AVAILABLE"));
        mvc.perform(get("/api/drivers/me").with(TestJwts.driver(driverId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("AVAILABLE"))
                .andExpect(jsonPath("$.profile.vehicle.plate").value("KA01AB1234"))
                .andExpect(jsonPath("$.lastSeenAt").isNotEmpty())
                .andExpect(jsonPath("$.tripId").doesNotExist());
        position("/location", 12.98, 77.60).andExpect(status().isAccepted());

        mvc.perform(post("/api/drivers/me/offline").with(TestJwts.driver(driverId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OFFLINE"));
        position("/location", 12.98, 77.60)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_ONLINE"));
    }

    @Test
    void aPositionOffTheMapIsRefused() throws Exception {
        position("/online", 89.0, 77.59)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("lat"));
    }

    private ResultActions position(String path, double lat, double lng) throws Exception {
        return mvc.perform(post("/api/drivers/me" + path)
                .with(TestJwts.driver(driverId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lat\": %s, \"lng\": %s}".formatted(lat, lng)));
    }
}
